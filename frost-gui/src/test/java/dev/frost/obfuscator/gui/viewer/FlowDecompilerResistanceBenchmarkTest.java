package dev.frost.obfuscator.gui.viewer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.frost.obfuscator.config.ObfuscationConfig;
import dev.frost.obfuscator.config.TransformerProfiles;
import dev.frost.obfuscator.engine.ClassPool;
import dev.frost.obfuscator.remapper.MappingCollector;
import dev.frost.obfuscator.transformer.TransformerConfig;
import dev.frost.obfuscator.transformer.flow.FlowObfuscationTransformer;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.ToIntFunction;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

/** Opt-in correctness and protection corpus using the decompilers shipped with the desktop viewer. */
class FlowDecompilerResistanceBenchmarkTest {
    private static final List<DecompilerBackend> DECOMPILERS = List.of(
            new CfrBackend(), new VineflowerBackend(), new ProcyonBackend());
    private static volatile long runtimeSink;

    @Test
    void flowBackendsRetainComplexityAcrossControlFlowShapesAndPublicDecompilers() throws Exception {
        Assumptions.assumeTrue(Boolean.getBoolean("frost.runDecompilerAudits"),
                "Decompiler audits are opt-in; run with -Dfrost.runDecompilerAudits=true");

        Path reportDirectory = Path.of("build", "reports", "decompiler-audit");
        Files.createDirectories(reportDirectory);
        List<Fixture> fixtures = fixtures();
        JarArtifact baseline = writeJar(reportDirectory.resolve("corpus-baseline.jar"), fixtureNodes(fixtures));
        warmFlowTransformer(fixtures);
        List<AuditTarget> targets = new ArrayList<>();
        addFrostTarget(targets, reportDirectory, fixtures, "hybrid", strongFlowConfig("hybrid"));
        addFrostTarget(targets, reportDirectory, fixtures, "ssa", strongFlowConfig("ssa"));
        addFrostTarget(targets, reportDirectory, fixtures, "basic", profileFlowConfig("basic"));
        addFrostTarget(targets, reportDirectory, fixtures, "balanced", profileFlowConfig("balanced"));
        addFrostTarget(targets, reportDirectory, fixtures, "strong", profileFlowConfig("strong"));
        addFrostTarget(targets, reportDirectory, fixtures, "maximum", profileFlowConfig("maximum"));
        targets.addAll(externalTargets(fixtures));
        assertFalse(targets.isEmpty(), "frost.auditTargets did not select any target");
        RuntimeProfile baselineRuntime = measureRuntime(baseline, fixtures);

        List<String> details = new ArrayList<>();
        details.add("target\tfixture\tdecompiler\tbaselineBytes\tprotectedBytes\tbyteGrowth"
                + "\tbaselineChars\tprotectedChars\tbaselineControls\tprotectedControls\tstatus");
        List<String> summary = new ArrayList<>();
        summary.add("target\tbaselineBytes\tprotectedBytes\tbyteGrowth\tsemanticStatus"
                + "\trows\toutputs\tmethodFailures\tinvocationFailures"
                + "\tdecompiledBaselineControls\tdecompiledProtectedControls"
                + "\ttransformMillis\tbaselineRuntimeNanosPerCall"
                + "\truntimeNanosPerCall\truntimeVsBaseline");
        List<String> collapsed = new ArrayList<>();
        List<String> runtimeDetails = new ArrayList<>();
        runtimeDetails.add("target\tfixture\tbaselineNanosPerCall\ttargetNanosPerCall\truntimeVsBaseline");
        appendRuntimeDetails(runtimeDetails, "baseline", baselineRuntime, baselineRuntime);
        Map<String, String> baselineSources = new LinkedHashMap<>();

        for (AuditTarget target : targets) {
            verifySemantics(target, fixtures);
            RuntimeProfile targetRuntime = measureRuntime(target.artifact(), fixtures);
            appendRuntimeDetails(runtimeDetails, target.id(), baselineRuntime, targetRuntime);
            TargetStats stats = new TargetStats();
            for (Fixture fixture : fixtures) {
                String classEntry = classEntry(fixture.type());
                int baselineBytes = baseline.classBytes(classEntry);
                int protectedBytes = target.artifact().classBytes(classEntry);
                String growth = ratio(protectedBytes, baselineBytes);
                for (DecompilerBackend decompiler : DECOMPILERS) {
                    stats.rows++;
                    try {
                        String cacheKey = fixture.id() + "/" + decompiler.id();
                        String baselineSource = baselineSources.computeIfAbsent(cacheKey, ignored -> {
                            try {
                                return decompiler.decompile(baseline.path(), classEntry).source();
                            } catch (Exception failure) {
                                throw new DecompilerAuditException(failure);
                            }
                        });
                        String protectedSource = decompiler.decompile(target.artifact().path(), classEntry).source();
                        int baselineControls = controlStructures(baselineSource);
                        int protectedControls = controlStructures(protectedSource);
                        boolean methodFailure = containsMethodFailure(protectedSource);
                        stats.outputs++;
                        if (methodFailure) {
                            stats.methodFailures++;
                        } else {
                            stats.decompiledBaselineControls += baselineControls;
                            stats.decompiledProtectedControls += protectedControls;
                            if (target.gated() && protectedControls <= baselineControls) {
                                collapsed.add(target.id() + "/" + fixture.id() + "/" + decompiler.id());
                            }
                        }
                        details.add(String.join("\t", target.id(), fixture.id(), decompiler.id(),
                                Integer.toString(baselineBytes), Integer.toString(protectedBytes), growth,
                                Integer.toString(baselineSource.length()), Integer.toString(protectedSource.length()),
                                Integer.toString(baselineControls), Integer.toString(protectedControls),
                                methodFailure ? "method-failed" : "decompiled"));
                        Files.writeString(reportDirectory.resolve(decompiler.id() + "-" + fixture.id()
                                        + "-baseline.java"), baselineSource, StandardCharsets.UTF_8);
                        Files.writeString(reportDirectory.resolve(safeFilePart(target.id()) + "-"
                                        + decompiler.id() + "-" + fixture.id() + "-protected.java"),
                                protectedSource, StandardCharsets.UTF_8);
                    } catch (DecompilerAuditException failure) {
                        stats.invocationFailures++;
                        details.add(failedRow(target.id(), fixture.id(), decompiler.id(), baselineBytes,
                                protectedBytes, growth, failure.getCause()));
                    } catch (Exception failure) {
                        stats.invocationFailures++;
                        details.add(failedRow(target.id(), fixture.id(), decompiler.id(), baselineBytes,
                                protectedBytes, growth, failure));
                    }
                }
            }
            summary.add(String.join("\t", target.id(), Integer.toString(baseline.totalClassBytes()),
                    Integer.toString(target.artifact().totalClassBytes()),
                    ratio(target.artifact().totalClassBytes(), baseline.totalClassBytes()), "passed",
                    Integer.toString(stats.rows), Integer.toString(stats.outputs),
                    Integer.toString(stats.methodFailures), Integer.toString(stats.invocationFailures),
                    Integer.toString(stats.decompiledBaselineControls),
                    Integer.toString(stats.decompiledProtectedControls),
                    target.transformNanos() < 0 ? "-" : millis(target.transformNanos()),
                    nanosPerCall(baselineRuntime.aggregate()),
                    nanosPerCall(targetRuntime.aggregate()),
                    runtimeRatio(targetRuntime.aggregate(), baselineRuntime.aggregate())));
            assertTrue(stats.outputs >= fixtures.size() * 2,
                    () -> "At least two pinned decompilers must produce comparable output for " + target.id());
            if (target.gated()) {
                assertEquals(0, stats.invocationFailures,
                        () -> "Pinned decompiler invocation failed for " + target.id());
            }
            int failureFloor = switch (target.id()) {
                case "hybrid" -> 6;
                case "ssa" -> 11;
                case "basic" -> 7;
                case "balanced", "strong" -> 8;
                case "maximum" -> 7;
                default -> 0;
            };
            if (failureFloor > 0) {
                assertTrue(stats.methodFailures >= failureFloor,
                        () -> target.id() + " lost its " + failureFloor
                                + "-failure resistance floor: "
                                + stats.methodFailures + "/" + stats.rows);
            }
            long growthLeft = target.artifact().totalClassBytes();
            long growthRight = baseline.totalClassBytes();
            boolean withinGrowthBudget = switch (target.id()) {
                case "basic" -> growthLeft * 20 <= growthRight * 27;    // 1.35x
                case "balanced" -> growthLeft * 4 <= growthRight * 11;  // 2.75x
                case "strong" -> growthLeft * 4 <= growthRight * 13;    // 3.25x
                case "hybrid" -> growthLeft * 2 <= growthRight * 7;     // 3.50x
                case "maximum" -> growthLeft * 4 <= growthRight * 15;   // 3.75x
                case "ssa" -> growthLeft * 4 <= growthRight * 29;       // 7.25x
                default -> true;
            };
            if (target.gated()) {
                assertTrue(withinGrowthBudget,
                        () -> target.id() + " exceeded its profile corpus growth budget: "
                                + growthRight + " -> " + growthLeft);
            }
        }

        Files.write(reportDirectory.resolve("flow-corpus.tsv"), details, StandardCharsets.UTF_8);
        Files.write(reportDirectory.resolve("flow-summary.tsv"), summary, StandardCharsets.UTF_8);
        Files.write(reportDirectory.resolve("flow-runtime.tsv"), runtimeDetails, StandardCharsets.UTF_8);
        assertTrue(collapsed.isEmpty(),
                () -> "Decompiler(s) reconstructed Frost flow without extra complexity: " + collapsed);
    }

    private AuditTarget frostTarget(Path reportDirectory, List<Fixture> fixtures,
                                    String id, TransformerConfig config) throws IOException {
        List<ClassNode> protectedNodes = fixtureNodes(fixtures);
        ClassPool pool = new ClassPool();
        protectedNodes.forEach(node -> pool.addClass(node.name, node));
        long started = System.nanoTime();
        new FlowObfuscationTransformer().transform(pool, new MappingCollector(), config);
        long transformNanos = System.nanoTime() - started;
        JarArtifact artifact = writeJar(reportDirectory.resolve(id + "-protected.jar"), protectedNodes);
        return new AuditTarget(id, artifact, true, transformNanos);
    }

    private void addFrostTarget(List<AuditTarget> targets, Path reportDirectory,
                                List<Fixture> fixtures, String id,
                                TransformerConfig config) throws IOException {
        if (auditTargetEnabled(id)) {
            targets.add(frostTarget(reportDirectory, fixtures, id, config));
        }
    }

    private boolean auditTargetEnabled(String id) {
        String configured = System.getProperty("frost.auditTargets", "").trim();
        if (configured.isEmpty()) return true;
        return Arrays.stream(configured.split("[,;\\s]+"))
                .map(String::trim)
                .anyMatch(id::equalsIgnoreCase);
    }

    private void warmFlowTransformer(List<Fixture> fixtures) throws IOException {
        List<ClassNode> nodes = fixtureNodes(fixtures);
        ClassPool pool = new ClassPool();
        nodes.forEach(node -> pool.addClass(node.name, node));
        new FlowObfuscationTransformer().transform(
                pool, new MappingCollector(), strongFlowConfig("hybrid"));
    }

    /**
     * Optional comparison inputs use: -Dfrost.comparisonJars="skid=path/to/skid.jar;other=...".
     * Every JAR must preserve the corpus class names so identical entries and semantics are compared.
     */
    private List<AuditTarget> externalTargets(List<Fixture> fixtures) throws IOException {
        String configured = System.getProperty("frost.comparisonJars", "").trim();
        if (configured.isEmpty()) return List.of();
        List<AuditTarget> targets = new ArrayList<>();
        for (String token : configured.split(";")) {
            if (token.isBlank()) continue;
            int separator = token.indexOf('=');
            if (separator <= 0 || separator == token.length() - 1) {
                throw new IllegalArgumentException("Comparison JAR must use name=path syntax: " + token);
            }
            String id = token.substring(0, separator).trim();
            Path path = Path.of(token.substring(separator + 1).trim()).toAbsolutePath().normalize();
            if (!Files.isRegularFile(path)) throw new IOException("Missing comparison JAR: " + path);
            targets.add(new AuditTarget(id, inspectJar(path, fixtures), false, -1));
        }
        return List.copyOf(targets);
    }

    private void verifySemantics(AuditTarget target, List<Fixture> fixtures) throws Exception {
        URL[] urls = {target.artifact().path().toUri().toURL()};
        try (URLClassLoader loader = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
            for (Fixture fixture : fixtures) {
                Class<?> loaded = Class.forName(fixture.type().getName(), true, loader);
                Class<?>[] signature = new Class<?>[fixture.arity()];
                Arrays.fill(signature, int.class);
                Method method = loaded.getDeclaredMethod("compute", signature);
                method.setAccessible(true);
                for (int[] input : fixture.inputs()) {
                    Object[] arguments = Arrays.stream(input).boxed().toArray();
                    int expected = fixture.oracle().applyAsInt(input);
                    assertEquals(expected, method.invoke(null, arguments),
                            () -> target.id() + "/" + fixture.id() + Arrays.toString(input));
                }
            }
        }
    }

    private RuntimeProfile measureRuntime(JarArtifact artifact, List<Fixture> fixtures) throws Exception {
        int warmupRounds = Math.max(1, Integer.getInteger("frost.runtimeWarmupRounds", 5_000));
        int measuredRounds = Math.max(1, Integer.getInteger("frost.runtimeMeasuredRounds", 25_000));
        int trials = Math.max(1, Integer.getInteger("frost.runtimeTrials", 3));
        URL[] urls = {artifact.path().toUri().toURL()};
        try (URLClassLoader loader = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
            List<RuntimeCall> calls = new ArrayList<>(fixtures.size());
            for (Fixture fixture : fixtures) {
                Class<?> loaded = Class.forName(fixture.type().getName(), true, loader);
                Class<?>[] signature = new Class<?>[fixture.arity()];
                Arrays.fill(signature, int.class);
                Method method = loaded.getDeclaredMethod("compute", signature);
                method.setAccessible(true);
                List<Object[]> arguments = fixture.inputs().stream()
                        .map(input -> Arrays.stream(input).boxed().toArray())
                        .toList();
                calls.add(new RuntimeCall(fixture.id(), method, arguments));
            }

            long checksum = 0;
            long totalNanos = 0;
            long totalInvocations = 0;
            Map<String, RuntimeMeasurement> byFixture = new LinkedHashMap<>();
            for (RuntimeCall call : calls) {
                checksum ^= executeRuntimeRounds(call, warmupRounds);
                long bestNanos = Long.MAX_VALUE;
                for (int trial = 0; trial < trials; trial++) {
                    long started = System.nanoTime();
                    checksum ^= executeRuntimeRounds(call, measuredRounds);
                    bestNanos = Math.min(bestNanos, System.nanoTime() - started);
                }
                RuntimeMeasurement measurement = new RuntimeMeasurement(bestNanos, measuredRounds);
                byFixture.put(call.fixture(), measurement);
                totalNanos += bestNanos;
                totalInvocations += measuredRounds;
            }
            runtimeSink ^= checksum;
            return new RuntimeProfile(
                    new RuntimeMeasurement(totalNanos, totalInvocations),
                    java.util.Collections.unmodifiableMap(new LinkedHashMap<>(byFixture)));
        }
    }

    private long executeRuntimeRounds(RuntimeCall call, int rounds) throws Exception {
        long checksum = 0x9E3779B97F4A7C15L;
        for (int round = 0; round < rounds; round++) {
            Object[] arguments = call.arguments().get(Math.floorMod(round, call.arguments().size()));
            int result = (Integer) call.method().invoke(null, arguments);
            checksum = Long.rotateLeft(checksum, 7) ^ Integer.toUnsignedLong(result);
        }
        return checksum;
    }

    private void appendRuntimeDetails(List<String> rows, String target,
                                      RuntimeProfile baseline, RuntimeProfile measured) {
        for (Map.Entry<String, RuntimeMeasurement> entry : measured.byFixture().entrySet()) {
            RuntimeMeasurement baselineMeasurement = baseline.byFixture().get(entry.getKey());
            rows.add(String.join("\t", target, entry.getKey(),
                    nanosPerCall(baselineMeasurement), nanosPerCall(entry.getValue()),
                    runtimeRatio(entry.getValue(), baselineMeasurement)));
        }
    }

    private TransformerConfig strongFlowConfig(String backend) {
        TransformerConfig config = new TransformerConfig();
        config.setOptions(new LinkedHashMap<>(Map.ofEntries(
                Map.entry("backend", backend),
                Map.entry("mode", "heavy"),
                Map.entry("flatten", true),
                Map.entry("flatten-probability", 100),
                Map.entry("flatten-min-blocks", 3),
                Map.entry("flatten-max-blocks", 96),
                Map.entry("flatten-min-complexity", 1),
                Map.entry("flatten-cost-budget", 2048),
                Map.entry("dispatcher-styles", "lookup,computed,nested,split"),
                Map.entry("partial-flattening-rate", 0),
                Map.entry("flatten-hot-loops", true),
                Map.entry("state-reencode-rate", 100),
                Map.entry("fake-dispatcher-states", 4),
                Map.entry("ssa-dispatcher-groups", 4),
                Map.entry("ssa-shuffle-layout", true),
                Map.entry("block-clone-rate", 50),
                Map.entry("exception-guards", true),
                Map.entry("stack-noise", false),
                Map.entry("predicate-rate", 60),
                Map.entry("max-predicates-per-method", 12),
                Map.entry("predicate-cost-budget", 512),
                Map.entry("predicate-camouflage-rate", 35),
                Map.entry("interprocedural-seed-threading", true),
                Map.entry("seed-threading-rate", 100),
                Map.entry("max-seeded-methods-per-class", 8),
                Map.entry("seed-source-preference", 100),
                Map.entry("min-method-instructions", 1),
                Map.entry("max-method-instructions", 5000),
                Map.entry("max-output-method-instructions", 16000),
                Map.entry("seed", 0x5f3759dfL)
        )));
        return config;
    }

    private TransformerConfig profileFlowConfig(String profileName) {
        ObfuscationConfig config = new ObfuscationConfig();
        TransformerProfiles.apply(config, profileName);
        TransformerConfig flow = config.getTransformerConfig("flow-obfuscation");
        long seed = profileName.equals("basic") ? 0x51a7eL : 0x51a7eL ^ profileName.hashCode();
        flow.getOptions().put("seed", seed);
        return flow;
    }

    private List<Fixture> fixtures() {
        return List.of(
                new Fixture("loop", FlowAuditLoopFixture.class, 1,
                        List.of(new int[]{-3}, new int[]{0}, new int[]{1}, new int[]{2},
                                new int[]{7}, new int[]{32}),
                        values -> FlowAuditLoopFixture.compute(values[0])),
                new Fixture("switch", FlowAuditSwitchFixture.class, 1,
                        List.of(new int[]{-2}, new int[]{0}, new int[]{1}, new int[]{3},
                                new int[]{9}, new int[]{24}),
                        values -> FlowAuditSwitchFixture.compute(values[0])),
                new Fixture("diamond", FlowAuditDiamondFixture.class, 2,
                        List.of(new int[]{-17, -3}, new int[]{0, 0}, new int[]{2, 5},
                                new int[]{9, 4}, new int[]{100, -7}),
                        values -> FlowAuditDiamondFixture.compute(values[0], values[1])),
                new Fixture("call-chain", FlowAuditCallChainFixture.class, 1,
                        List.of(new int[]{-19}, new int[]{-1}, new int[]{0}, new int[]{1},
                                new int[]{7}, new int[]{41}),
                        values -> FlowAuditCallChainFixture.compute(values[0])),
                new Fixture("exception-region", FlowAuditExceptionFixture.class, 1,
                        List.of(new int[]{-19}, new int[]{-2}, new int[]{0}, new int[]{5},
                                new int[]{31}),
                        values -> FlowAuditExceptionFixture.compute(values[0])),
                new Fixture("category-two", FlowAuditCategoryTwoFixture.class, 2,
                        List.of(new int[]{Integer.MIN_VALUE, -1}, new int[]{-17, 9},
                                new int[]{0, 0}, new int[]{7, 41},
                                new int[]{Integer.MAX_VALUE, 0x13579bdf}),
                        values -> FlowAuditCategoryTwoFixture.compute(values[0], values[1])),
                new Fixture("array-state", FlowAuditArrayFixture.class, 1,
                        List.of(new int[]{-31}, new int[]{-1}, new int[]{0}, new int[]{7},
                                new int[]{42}),
                        values -> FlowAuditArrayFixture.compute(values[0])),
                new Fixture("nested-loop", FlowAuditNestedLoopFixture.class, 1,
                        List.of(new int[]{-3}, new int[]{0}, new int[]{1}, new int[]{4},
                                new int[]{9}, new int[]{32}),
                        values -> FlowAuditNestedLoopFixture.compute(values[0]))
        );
    }

    private int controlStructures(String source) {
        int count = 0;
        for (String token : List.of("if (", "if(", "switch (", "switch(", "while (", "while(",
                "for (", "for(", "catch (", "catch(")) {
            int offset = 0;
            while ((offset = source.indexOf(token, offset)) >= 0) {
                count++;
                offset += token.length();
            }
        }
        return count;
    }

    private boolean containsMethodFailure(String source) {
        String normalized = source.toLowerCase(Locale.ROOT);
        return normalized.contains("exception decompiling")
                || normalized.contains("failed to decompile")
                || normalized.contains("decompilation failed")
                || normalized.contains("couldn't be decompiled")
                || normalized.contains("could not be decompiled")
                || normalized.contains("an error occurred while decompiling this method");
    }

    private List<ClassNode> fixtureNodes(List<Fixture> fixtures) throws IOException {
        List<ClassNode> nodes = new ArrayList<>(fixtures.size());
        for (Fixture fixture : fixtures) nodes.add(fixtureNode(fixture.type()));
        return nodes;
    }

    private ClassNode fixtureNode(Class<?> type) throws IOException {
        String resource = "/" + type.getName().replace('.', '/') + ".class";
        try (InputStream input = type.getResourceAsStream(resource)) {
            if (input == null) throw new IOException("Missing fixture class " + resource);
            ClassNode node = new ClassNode();
            new ClassReader(input).accept(node, 0);
            return node;
        }
    }

    private JarArtifact writeJar(Path path, List<ClassNode> nodes) throws IOException {
        Files.createDirectories(path.toAbsolutePath().normalize().getParent());
        Map<String, Integer> sizes = new LinkedHashMap<>();
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(path))) {
            for (ClassNode node : nodes) {
                ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
                node.accept(writer);
                byte[] classBytes = writer.toByteArray();
                String entry = node.name + ".class";
                sizes.put(entry, classBytes.length);
                output.putNextEntry(new JarEntry(entry));
                output.write(classBytes);
                output.closeEntry();
            }
        }
        return new JarArtifact(path.toAbsolutePath().normalize(), sizes);
    }

    private JarArtifact inspectJar(Path path, List<Fixture> fixtures) throws IOException {
        Map<String, Integer> sizes = new LinkedHashMap<>();
        try (JarFile jar = new JarFile(path.toFile())) {
            for (Fixture fixture : fixtures) {
                String name = classEntry(fixture.type());
                JarEntry entry = jar.getJarEntry(name);
                if (entry == null) throw new IOException(path + " does not contain " + name);
                try (InputStream input = jar.getInputStream(entry)) {
                    sizes.put(name, input.readAllBytes().length);
                }
            }
        }
        return new JarArtifact(path, sizes);
    }

    private String failedRow(String target, String fixture, String decompiler,
                             int baselineBytes, int protectedBytes, String growth, Throwable failure) {
        return String.join("\t", target, fixture, decompiler, Integer.toString(baselineBytes),
                Integer.toString(protectedBytes), growth, "-", "-", "-", "-",
                "failed: " + failure.getClass().getSimpleName() + ": " + clean(failure.getMessage()));
    }

    private String ratio(int numerator, int denominator) {
        return String.format(Locale.ROOT, "%.2fx", (double) numerator / denominator);
    }

    private String millis(long nanos) {
        return String.format(Locale.ROOT, "%.3f", nanos / 1_000_000.0);
    }

    private String nanosPerCall(RuntimeMeasurement measurement) {
        return String.format(Locale.ROOT, "%.1f", measurement.nanosPerCall());
    }

    private String runtimeRatio(RuntimeMeasurement measurement, RuntimeMeasurement baseline) {
        return String.format(Locale.ROOT, "%.2fx",
                measurement.nanosPerCall() / baseline.nanosPerCall());
    }

    private String classEntry(Class<?> type) {
        return type.getName().replace('.', '/') + ".class";
    }

    private String safeFilePart(String value) {
        return value.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private String clean(String value) {
        return value == null ? "" : value.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ');
    }

    private record Fixture(String id, Class<?> type, int arity, List<int[]> inputs,
                           ToIntFunction<int[]> oracle) {}

    private record JarArtifact(Path path, Map<String, Integer> classBytes) {
        private JarArtifact {
            classBytes = Map.copyOf(classBytes);
        }

        int classBytes(String entry) throws IOException {
            Integer size = classBytes.get(entry);
            if (size == null) throw new IOException(path + " does not contain " + entry);
            return size;
        }

        int totalClassBytes() {
            return classBytes.values().stream().mapToInt(Integer::intValue).sum();
        }
    }

    private record AuditTarget(String id, JarArtifact artifact, boolean gated, long transformNanos) {}

    private record RuntimeCall(String fixture, Method method, List<Object[]> arguments) {}

    private record RuntimeProfile(RuntimeMeasurement aggregate,
                                  Map<String, RuntimeMeasurement> byFixture) {}

    private record RuntimeMeasurement(long elapsedNanos, long invocations) {
        double nanosPerCall() {
            return (double) elapsedNanos / invocations;
        }
    }

    private static final class TargetStats {
        int rows;
        int outputs;
        int methodFailures;
        int invocationFailures;
        int decompiledBaselineControls;
        int decompiledProtectedControls;
    }

    private static final class DecompilerAuditException extends RuntimeException {
        private DecompilerAuditException(Throwable cause) {
            super(cause);
        }
    }
}

final class FlowAuditLoopFixture {
    private FlowAuditLoopFixture() {}

    static int compute(int limit) {
        int result = 7;
        int index = 0;
        while (index < limit) {
            if ((index & 1) == 0) result += index * 3;
            else if (index % 3 == 0) result ^= index + 11;
            else result -= index;
            index++;
        }
        return result;
    }
}

final class FlowAuditSwitchFixture {
    private FlowAuditSwitchFixture() {}

    static int compute(int limit) {
        int state = 0x13579b;
        for (int index = 0; index < limit; index++) {
            switch ((state ^ index) & 3) {
                case 0 -> state += index * 5 + 3;
                case 1 -> state ^= Integer.rotateLeft(index + 11, index & 7);
                case 2 -> state -= (index >>> 1) + 9;
                default -> state = Integer.rotateLeft(state, 3) ^ index;
            }
            if ((state & 8) != 0) state ^= 0x55aa55aa;
        }
        return state;
    }
}

final class FlowAuditDiamondFixture {
    private FlowAuditDiamondFixture() {}

    static int compute(int left, int right) {
        int first = left < right ? left * 3 + right : left - right * 5;
        int second;
        if (((left ^ right) & 1) == 0) second = Integer.rotateLeft(first, 5) ^ right;
        else second = Integer.rotateRight(first, 3) + left;
        return second > 0 ? second ^ 0x2468ace : -second + 17;
    }
}

final class FlowAuditCallChainFixture {
    private FlowAuditCallChainFixture() {}

    static int compute(int value) {
        int first = stageOne(value);
        return stageTwo(first, value);
    }

    private static int stageOne(int value) {
        if (value < 0) return Integer.rotateRight(-value * 7 + 3, 2);
        if ((value & 1) == 0) return Integer.rotateLeft(value + 0x1357, 5);
        return value * 11 - 9;
    }

    private static int stageTwo(int first, int original) {
        return switch ((first ^ original) & 3) {
            case 0 -> first + original * 3;
            case 1 -> Integer.rotateLeft(first, original & 15) ^ 0x2468ace;
            case 2 -> first - Integer.rotateRight(original, 3);
            default -> (first ^ original) + 17;
        };
    }
}

final class FlowAuditExceptionFixture {
    private FlowAuditExceptionFixture() {}

    static int compute(int value) {
        int result = value ^ 0x13579b;
        for (int index = -2; index <= 2; index++) {
            try {
                if (value == -19 && index == 1) {
                    throw new IllegalArgumentException("audit");
                }
                int divisor = ((value ^ index) & 3) + 1;
                result += (value * 31 + index * 7) / divisor;
            } catch (IllegalArgumentException failure) {
                result ^= value + index * 17;
            } finally {
                result = Integer.rotateLeft(result, 1) ^ (index * 13);
            }
        }
        return result;
    }
}

final class FlowAuditCategoryTwoFixture {
    private FlowAuditCategoryTwoFixture() {}

    static int compute(int left, int right) {
        long state = ((long) left << 32) ^ Integer.toUnsignedLong(right);
        for (int round = 0; round < 5; round++) {
            long mixed = state + 0x9e3779b97f4a7c15L + round;
            if (((mixed >>> (round + 1)) & 1L) == 0L) {
                state = Long.rotateLeft(mixed ^ Integer.toUnsignedLong(left), round + 7);
            } else {
                state = Long.rotateRight(mixed + Integer.toUnsignedLong(right), round + 3);
            }
            state ^= state >>> 29;
        }
        return (int) (state ^ (state >>> 32));
    }
}

final class FlowAuditArrayFixture {
    private FlowAuditArrayFixture() {}

    static int compute(int seed) {
        int[] state = new int[7];
        for (int index = 0; index < state.length; index++) {
            int value = seed + index * 0x1357;
            state[index] = Integer.rotateLeft(value ^ 0x2468ace, index + 1);
        }
        int result = seed;
        for (int index = state.length - 1; index >= 0; index--) {
            switch ((state[index] ^ result) & 3) {
                case 0 -> result += state[index];
                case 1 -> result ^= Integer.rotateRight(state[index], index + 1);
                case 2 -> result -= state[index] * 3;
                default -> result = Integer.rotateLeft(result, 5) ^ state[index];
            }
        }
        return result;
    }
}

final class FlowAuditNestedLoopFixture {
    private FlowAuditNestedLoopFixture() {}

    static int compute(int requestedLimit) {
        int limit = Math.max(0, Math.min(requestedLimit, 12));
        int result = 0x55aa;
        for (int outer = 0; outer < limit; outer++) {
            for (int inner = outer; inner < limit + 3; inner++) {
                if (((outer + inner) & 3) == 0) continue;
                result ^= Integer.rotateLeft(outer * 31 + inner, inner & 7);
                if ((result & 0x1f) == 7) break;
                result += outer - inner;
            }
            if ((result & 1) == 0) result = Integer.rotateRight(result, 1) ^ outer;
        }
        return result;
    }
}
