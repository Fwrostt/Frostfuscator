package dev.frost.obfuscator.integration;

import dev.frost.obfuscator.config.FrostJNIConfig;
import dev.frost.obfuscator.config.ObfuscationConfig;
import dev.frost.obfuscator.config.TransformerProfiles;
import dev.frost.obfuscator.engine.ObfuscationEngine;
import dev.frost.obfuscator.testkit.FixtureJarFactory;
import dev.frost.obfuscator.transformer.TransformerConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Retained end-to-end evidence for the actual production profiles. This intentionally exercises
 * the complete enabled profile instead of reconstructing a hand-picked transformer subset.
 */
class ProductionProfilePipelineAuditTest {
    private static final List<String> PROFILES = List.of("basic", "balanced", "strong", "maximum");
    private static final Map<String, Double> CLASS_GROWTH_CEILINGS = Map.of(
            "basic", 1.75,
            "balanced", 10.50,
            "strong", 25.00,
            "maximum", 35.00
    );
    private static final String[] APPLICATION_ARGUMENTS = {"profile-audit", "stable"};
    private static volatile int runtimeChecksum;

    @TempDir
    Path tempDir;

    @Test
    void productionProfilesPreserveRepresentativeApplicationSemanticsWithinMeasuredBudgets() throws Exception {
        assumeTrue(Boolean.getBoolean("frost.runProfilePipelineAudit"),
                "Enable with -Dfrost.runProfilePipelineAudit=true");

        Path reportDirectory = Path.of("build", "reports", "profile-pipeline-audit");
        Files.createDirectories(reportDirectory);
        Path generatedInput = FixtureJarFactory.buildMulticlassJar(tempDir);
        Path retainedInput = reportDirectory.resolve("profile-corpus-baseline.jar");
        Files.copy(generatedInput, retainedInput, StandardCopyOption.REPLACE_EXISTING);

        verifyReadableClasses(retainedInput);
        long baselineJarBytes = Files.size(retainedInput);
        long baselineClassBytes = classBytes(retainedInput);
        RuntimeResult baselineRuntime = executeAndMeasure(retainedInput);

        List<String> summary = new ArrayList<>();
        summary.add("profile\tbaselineJarBytes\tprotectedJarBytes\tjarGrowth"
                + "\tbaselineClassBytes\tprotectedClassBytes\tclassGrowth"
                + "\ttransformMillis\tbaselineRuntimeNanosPerCall\truntimeNanosPerCall"
                + "\truntimeVsBaseline\tsemanticStatus\tclassEntries\tenabledTransformers");
        List<String> transformerInventory = new ArrayList<>();
        transformerInventory.add("profile\ttransformer");

        for (String profile : selectedProfiles()) {
            Path output = reportDirectory.resolve("profile-" + profile + ".jar");
            Files.deleteIfExists(output);
            ObfuscationConfig config = profileConfig(profile, retainedInput, output, reportDirectory);
            List<String> enabled = enabledTransformers(config);
            enabled.forEach(name -> transformerInventory.add(profile + "\t" + name));

            long transformStart = System.nanoTime();
            new ObfuscationEngine(config, null).run();
            double transformMillis = (System.nanoTime() - transformStart) / 1_000_000.0;

            assertTrue(Files.isRegularFile(output), profile + " did not produce an output JAR");
            int classEntries = verifyReadableClasses(output);
            RuntimeResult protectedRuntime = executeAndMeasure(output);
            assertEquals(baselineRuntime.output(), protectedRuntime.output(),
                    profile + " changed the representative application's observable stdout");

            long protectedJarBytes = Files.size(output);
            long protectedClassBytes = classBytes(output);
            double classGrowth = protectedClassBytes / (double) baselineClassBytes;
            assertTrue(classGrowth <= CLASS_GROWTH_CEILINGS.get(profile),
                    () -> profile + " exceeded its representative full-profile class growth ceiling: "
                            + ratio(protectedClassBytes, baselineClassBytes));
            summary.add(String.join("\t",
                    profile,
                    Long.toString(baselineJarBytes),
                    Long.toString(protectedJarBytes),
                    ratio(protectedJarBytes, baselineJarBytes),
                    Long.toString(baselineClassBytes),
                    Long.toString(protectedClassBytes),
                    ratio(protectedClassBytes, baselineClassBytes),
                    decimal(transformMillis),
                    decimal(baselineRuntime.nanosPerCall()),
                    decimal(protectedRuntime.nanosPerCall()),
                    ratio(protectedRuntime.nanosPerCall(), baselineRuntime.nanosPerCall()),
                    "passed",
                    Integer.toString(classEntries),
                    Integer.toString(enabled.size())));
        }

        Files.writeString(reportDirectory.resolve("profile-summary.tsv"),
                String.join(System.lineSeparator(), summary) + System.lineSeparator(), StandardCharsets.UTF_8);
        Files.writeString(reportDirectory.resolve("profile-transformers.tsv"),
                String.join(System.lineSeparator(), transformerInventory) + System.lineSeparator(),
                StandardCharsets.UTF_8);
    }

    private ObfuscationConfig profileConfig(String profile, Path input, Path output,
                                             Path reportDirectory) {
        ObfuscationConfig config = new ObfuscationConfig();
        TransformerProfiles.apply(config, profile);
        TransformerProfiles.applySeed(config, 0x5f0a7L ^ profile.hashCode());
        config.setInput(input.toString());
        config.setOutput(output.toString());
        config.setExclusions(List.of());
        config.setInclusions(List.of());
        config.getLibraries().setRuntime(false);
        config.getLibraries().setRecursive(false);
        config.getLibraries().setStrict(false);
        config.getLibraries().setAutoDetect(false);
        config.getPerformance().setParallel(false);
        config.getMapping().setEnabled(false);
        FrostJNIConfig frostJNI = new FrostJNIConfig();
        frostJNI.setEnabled(false);
        config.setFrostJNI(frostJNI);

        TransformerConfig statistics = config.getTransformerConfig("statistics-report");
        if (statistics != null) {
            statistics.getOptions().put("output",
                    reportDirectory.resolve("profile-" + profile + "-statistics.json").toString());
        }
        String disabled = System.getProperty("frost.profilePipelineDisabledTransformers", "");
        for (String name : disabled.split("[,;\\s]+")) {
            TransformerConfig transformer = config.getTransformerConfig(name.trim());
            if (transformer != null) transformer.setEnabled(false);
        }
        return config;
    }

    private List<String> selectedProfiles() {
        String configured = System.getProperty("frost.profilePipelineProfiles", "").trim();
        if (configured.isEmpty()) return PROFILES;
        List<String> selected = java.util.Arrays.stream(configured.split("[,;\\s]+"))
                .map(value -> value.toLowerCase(Locale.ROOT))
                .filter(PROFILES::contains)
                .distinct()
                .toList();
        assertTrue(!selected.isEmpty(), "No valid profile selected from " + configured);
        return selected;
    }

    private List<String> enabledTransformers(ObfuscationConfig config) {
        return config.getTransformers().entrySet().stream()
                .filter(entry -> entry.getValue().isEnabled())
                .map(java.util.Map.Entry::getKey)
                .sorted()
                .toList();
    }

    private RuntimeResult executeAndMeasure(Path jarPath) throws Exception {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            assertNotNull(jar.getManifest(), jarPath + " has no manifest");
            String mainClass = jar.getManifest().getMainAttributes().getValue(Attributes.Name.MAIN_CLASS);
            assertNotNull(mainClass, jarPath + " has no manifest Main-Class");

            ClassLoader previousLoader = Thread.currentThread().getContextClassLoader();
            PrintStream previousOut = System.out;
            PrintStream previousErr = System.err;
            try (URLClassLoader loader = new URLClassLoader(
                    new java.net.URL[]{jarPath.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
                Thread.currentThread().setContextClassLoader(loader);
                Class<?> application = Class.forName(mainClass, true, loader);
                Method main = application.getMethod("main", String[].class);

                ByteArrayOutputStream stdout = new ByteArrayOutputStream();
                try (PrintStream captureOut = new PrintStream(stdout, true, StandardCharsets.UTF_8);
                     PrintStream captureErr = new PrintStream(OutputStream.nullOutputStream(), true,
                             StandardCharsets.UTF_8)) {
                    System.setOut(captureOut);
                    System.setErr(captureErr);
                    invokeMain(main);
                }
                String output = stdout.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");

                try (PrintStream sink = new PrintStream(OutputStream.nullOutputStream(), true,
                        StandardCharsets.UTF_8)) {
                    System.setOut(sink);
                    System.setErr(sink);
                    for (int i = 0; i < 5; i++) {
                        invokeMain(main);
                    }
                    long best = Long.MAX_VALUE;
                    for (int trial = 0; trial < 3; trial++) {
                        long start = System.nanoTime();
                        for (int iteration = 0; iteration < 25; iteration++) {
                            invokeMain(main);
                        }
                        best = Math.min(best, System.nanoTime() - start);
                    }
                    runtimeChecksum ^= output.hashCode();
                    return new RuntimeResult(output, best / 25.0);
                }
            } finally {
                System.setOut(previousOut);
                System.setErr(previousErr);
                Thread.currentThread().setContextClassLoader(previousLoader);
            }
        }
    }

    private void invokeMain(Method main) throws Exception {
        try {
            main.invoke(null, (Object) APPLICATION_ARGUMENTS);
        } catch (InvocationTargetException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof Exception nested) {
                throw nested;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw exception;
        }
    }

    private int verifyReadableClasses(Path jarPath) throws Exception {
        int count = 0;
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            for (var entry : jar.stream().filter(candidate -> candidate.getName().endsWith(".class")).toList()) {
                ClassNode node = new ClassNode();
                try (var input = jar.getInputStream(entry)) {
                    new ClassReader(input.readAllBytes()).accept(node, ClassReader.SKIP_FRAMES);
                }
                assertNotNull(node.name, "Could not read class " + entry.getName());
                count++;
            }
        }
        assertTrue(count > 0, jarPath + " contains no classes");
        return count;
    }

    private long classBytes(Path jarPath) throws Exception {
        long total = 0;
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            for (var entry : jar.stream().filter(candidate -> candidate.getName().endsWith(".class")).toList()) {
                total += entry.getSize();
            }
        }
        return total;
    }

    private String decimal(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private String ratio(double value, double baseline) {
        return String.format(Locale.ROOT, "%.2fx", value / baseline);
    }

    private record RuntimeResult(String output, double nanosPerCall) {
    }
}
