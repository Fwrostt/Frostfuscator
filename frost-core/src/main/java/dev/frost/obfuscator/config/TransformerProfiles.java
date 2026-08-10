package dev.frost.obfuscator.config;

import dev.frost.obfuscator.transformer.TransformerConfig;
import dev.frost.obfuscator.transformer.TransformerRegistry;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class TransformerProfiles {
    private static final Set<String> NAMES = Set.of("none", "basic", "balanced", "strong", "maximum");

    private TransformerProfiles() {
    }

    public static Set<String> names() {
        return NAMES;
    }

    public static void apply(ObfuscationConfig config, String profile) {
        String normalized = profile == null || profile.isBlank()
                ? "balanced"
                : profile.trim().toLowerCase(Locale.ROOT);
        if (!NAMES.contains(normalized)) {
            throw new IllegalArgumentException("Unknown profile '" + profile + "'. Use one of " + NAMES);
        }

        switch (normalized) {
            case "none" -> noPasses(config);
            case "basic" -> basic(config);
            case "strong" -> strong(config);
            case "maximum" -> maximum(config);
            default -> balanced(config);
        }
    }

    public static void applySeed(ObfuscationConfig config, long seed) {
        if (seed <= 0) {
            return;
        }
        config.setSeed(seed);
        for (TransformerConfig transformerConfig : config.getTransformers().values()) {
            transformerConfig.getOptions().putIfAbsent("seed", seed);
        }
    }

    private static void noPasses(ObfuscationConfig config) {
        config.setDictionary("alphabet");
        config.setPackageMode("keep");
        config.setFlattenPackage("obf");
        for (String name : TransformerRegistry.getAllNames()) {
            set(config, name, false, config.getTransformers()
                    .getOrDefault(name, new TransformerConfig())
                    .getOptions());
        }
    }

    private static void basic(ObfuscationConfig config) {
        noPasses(config);
        set(config, "remove-debug", true, options("remove-source-file", true, "remove-line-numbers", true, "remove-local-variables", true, "remove-parameters", true, "remove-kotlin-metadata", false));
        set(config, "string-splitting", false, stringSplittingOptions(2, 12, 4, 3, 0, 0));
        set(config, "string-encryption", true, options("mode", "lite", "min-length", 2, "max-method-instructions", 6000));
        set(config, "mixed-boolean-arithmetic", false, mixedBooleanArithmeticOptions(70, 1, 64, 256));
        set(config, "reflection-hiding", false, reflectionHidingOptions(70, 32, 128));
        // Compact control-flow protection: one high-value dispatcher per class plus live
        // argument-derived predicates elsewhere. No helper methods, class fields, fake states,
        // cloned blocks, or exception ranges are added.
        set(config, "flow-obfuscation", true, options(
                "backend", "hybrid",
                "mode", "lite",
                "exception-guards", false,
                "stack-noise", false,
                "flatten", true,
                "compact-flattening", true,
                "max-flattened-methods-per-class", 1,
                // Keep Basic on the zero-import direct path. Users can opt the one-method budget
                // into typed stack-phi normalization explicitly when transformation time matters less.
                "hybrid-ir-stack-normalization", false,
                "flatten-probability", 100,
                "flatten-min-blocks", 3,
                "flatten-max-blocks", 32,
                "flatten-min-complexity", 8,
                "flatten-cost-budget", 128,
                "dispatcher-styles", "lookup",
                "partial-flattening-rate", 0,
                "partial-region-rate", 100,
                "flatten-hot-loops", false,
                "compact-state-codec", true,
                "compact-live-state-alias", true,
                "state-reencode-rate", 100,
                "fake-dispatcher-states", 0,
                "block-clone-rate", 0,
                "ssa-dispatcher-groups", 1,
                "scattered-predicates", true,
                "predicate-rate", 8,
                "max-predicates-per-method", 2,
                "conditional-switch-rate", 35,
                "max-conditional-switches-per-method", 2,
                "interprocedural-seed-threading", true,
                "seed-threading-rate", 15,
                "min-seeded-methods-per-class", 1,
                "max-seeded-methods-per-class", 4,
                "seed-source-preference", 65,
                "predicate-families", "argument-derived,modular,reversible",
                "predicate-sources", "thread",
                "predicate-cost-budget", 12,
                "predicate-camouflage-rate", 0,
                "predicate-local-rate", 20,
                "volatile-predicate-state", false,
                "min-method-instructions", 8,
                "max-method-instructions", 5000,
                "max-output-method-instructions", 8000,
                "include-synthetic", false,
                "seed", 0));
        set(config, "class-rename", true, options("mode", "safe"));
        set(config, "field-rename", true, options("mode", "safe"));
        set(config, "method-rename", true, options("mode", "safe"));
        set(config, "kotlin-metadata-remap", true, options());
        set(config, "watermark", false, options("owner", "unknown", "id", "change-me", "class-annotations", true, "string-field", true, "field-name", "__frost$watermark"));
        set(config, "integrity", false, options());
        set(config, "statistics-report", false, options("format", "json", "output", "frost-report.json"));
    }

    private static void balanced(ObfuscationConfig config) {
        config.setDictionary("alphabet");
        config.setPackageMode("keep");
        config.setFlattenPackage("obf");
        set(config, "class-rename", true, options("mode", "aggressive"));
        set(config, "field-rename", true, options("mode", "aggressive"));
        set(config, "method-rename", true, options("mode", "aggressive"));
        set(config, "kotlin-metadata-remap", true, options());
        set(config, "local-variable-rename", true, options());
        set(config, "remove-debug", true, options("remove-source-file", true, "remove-line-numbers", true, "remove-local-variables", true, "remove-parameters", true, "remove-kotlin-metadata", false));
        set(config, "string-splitting", true, stringSplittingOptions(3, 20, 4, 4, 1, 1));
        set(config, "string-encryption", true, options("mode", "heavy", "min-length", 1, "max-method-instructions", 6000));
        set(config, "number-obfuscation", true, options("probability", 80, "max-per-method", 96, "max-per-class", 256, "max-method-instructions", 6000));
        set(config, "mixed-boolean-arithmetic", true, mixedBooleanArithmeticOptions(45, 1, 48, 192));
        set(config, "parameter-encryption", true, options("probability", 30));
        set(config, "flow-obfuscation", true, flowObfuscationOptions(7, 12, 45, 48, 64, 12000));
        set(config, "flow-outliner", true, options("probability", 25, "max-per-class", 16));
        set(config, "flow-range", true, options("probability", 35));
        // The hybrid flow backend already supplies stronger condition, exception, switch, and
        // layout rewrites in one bounded method transaction. Keep the standalone SSA variants
        // opt-in to avoid repeated import/lowering cycles and duplicate bytecode growth.
        set(config, "flow-condition", false, options("probability", 25, "max-per-method", 16));
        set(config, "flow-exception", false, options("strength", "GOOD"));
        set(config, "flow-switch", false, options("probability", 75));
        set(config, "control-flow-shuffling", false, options("probability", 50));
        set(config, "thread-interleaved-flow", false, threadInterleavedOptions(15, 1, 6));
        set(config, "line-number-mutation", true, options("min-line", 1000, "max-line", 9999));
        set(config, "method-salting", true, options("max-salts", 3, "probability", 60));
        set(config, "class-salting", true, options("fields-per-class", 2));
        set(config, "polymorphic-instruction", true, options("probability", 40));
        set(config, "stack-manipulation", true, options("probability", 8, "max-per-method", 16));
        set(config, "reflection-hiding", true, reflectionHidingOptions(35, 24, 96));
        set(config, "invoke-dynamic", true, options("probability", 35, "mutable-callsites", true));
        set(config, "metadata-noise", true, options("strings-per-class", 8, "deprecated", true, "signatures", true));
        commonProtection(config, true);
    }

    private static void strong(ObfuscationConfig config) {
        balanced(config);
        // Condy already hides and JVM-caches each string. Splitting first creates hundreds of
        // fragment methods which are then encrypted again, multiplying size and transform time.
        set(config, "string-splitting", false, stringSplittingOptions(4, 16, 3, 4, 0, 1));
        set(config, "string-encryption", true, options("mode", "condy", "min-length", 1, "max-method-instructions", 6000));
        set(config, "number-obfuscation", true, options("probability", 90, "max-per-method", 128, "max-per-class", 320, "max-method-instructions", 6000));
        set(config, "mixed-boolean-arithmetic", true, mixedBooleanArithmeticOptions(75, 2, 96, 384));
        set(config, "parameter-encryption", true, options("probability", 45));
        set(config, "flow-obfuscation", true, flowObfuscationOptions(9, 16, 70, 96, 96, 18000));
        set(config, "flow-outliner", true, options("probability", 35, "max-per-class", 22));
        set(config, "flow-range", true, options("probability", 48));
        set(config, "flow-condition", false, options("probability", 38, "max-per-method", 24));
        set(config, "flow-exception", false, options("strength", "AGGRESSIVE"));
        set(config, "thread-interleaved-flow", false, threadInterleavedOptions(15, 1, 8));
        set(config, "stack-manipulation", true, options("probability", 11, "max-per-method", 22));
        set(config, "reflection-hiding", true, reflectionHidingOptions(65, 40, 160));
        set(config, "invoke-dynamic", true, options("probability", 55, "mutable-callsites", true));
        set(config, "condy-indirection", true, options("probability", 45, "constants", true,
                "immediate-numbers", true, "class-literals", true, "bootstrap-arguments", true,
                "method-handles", true, "var-handles", true));
        set(config, "reference-hiding", true, options("probability", 65, "max-per-class", 144, "max-method-instructions", 6000));
        set(config, "metadata-noise", true, options("strings-per-class", 12, "deprecated", true, "signatures", true));
        set(config, "anti-debug", true, antiDebugOptions(false));
        set(config, "anti-decompiler", true, options());
        set(config, "junk-code", true, options("min-methods-per-class", 1, "max-methods-per-class", 3, "min-fields-per-class", 0, "max-fields-per-class", 2, "seed", 0));
        set(config, "bytecode-optimizer", true, options());
    }

    private static void maximum(ObfuscationConfig config) {
        strong(config);
        set(config, "string-splitting", false, stringSplittingOptions(4, 20, 2, 5, 0, 1));
        // JVM-cached Condy decryption is both stronger and substantially cheaper than expanding an
        // inline polymorphic loop and switch at every string use site.
        set(config, "string-encryption", true, options("mode", "condy", "min-length", 1, "max-method-instructions", 6000));
        set(config, "number-obfuscation", true, options("probability", 100, "max-per-method", 160, "max-per-class", 512, "max-method-instructions", 6000));
        set(config, "mixed-boolean-arithmetic", true, mixedBooleanArithmeticOptions(95, 2, 128, 512));
        set(config, "parameter-encryption", true, options("probability", 60));
        set(config, "flow-obfuscation", true, flowObfuscationOptions(12, 20, 90, 160, 128, 24000));
        set(config, "flow-outliner", true, options("probability", 45, "max-per-class", 28));
        set(config, "flow-range", true, options("probability", 60));
        set(config, "flow-condition", false, options("probability", 50, "max-per-method", 32));
        set(config, "flow-switch", false, options("probability", 90));
        set(config, "thread-interleaved-flow", false, threadInterleavedOptions(30, 2, 16));
        set(config, "stack-manipulation", true, options("probability", 14, "max-per-method", 28));
        set(config, "reflection-hiding", true, reflectionHidingOptions(85, 64, 256));
        set(config, "invoke-dynamic", true, options("probability", 75, "mutable-callsites", true));
        set(config, "condy-indirection", true, options("probability", 70, "constants", true,
                "immediate-numbers", true, "class-literals", true, "bootstrap-arguments", true,
                "method-handles", true, "var-handles", true));
        set(config, "reference-hiding", true, options("probability", 80, "max-per-class", 192, "max-method-instructions", 6000));
        set(config, "metadata-noise", true, options("strings-per-class", 18, "deprecated", true, "signatures", true));
        // Process enumeration is intentionally explicit opt-in even at Maximum. The remaining
        // cached entrypoint checks preserve anti-debug coverage without inspecting or disturbing
        // unrelated game/launcher processes on the host.
        set(config, "anti-debug", true, antiDebugOptions(false));
        set(config, "junk-code", true, options("min-methods-per-class", 2, "max-methods-per-class", 5, "min-fields-per-class", 1, "max-fields-per-class", 3, "seed", 0));
        // Decoy classes are explicit opt-in. Protecting them through the rest of Maximum caused a
        // multiplicative method/predicate explosion without strengthening application code.
        set(config, "fake-classes", false, fakeClassOptions(6, 4, 8, 1, 3));
        set(config, "jar-shrinker", true, options());
        // Generic ClassLoader#getResource access cannot transparently read the transformed paths.
        // Deleting originals breaks games; retaining them only duplicates data, so both transforms
        // remain explicit opt-in until an application-specific resource loader is configured.
        set(config, "resource-compression", false, options("remove-originals", false, "output-prefix", "META-INF/frostfuscator/resources/"));
        set(config, "resource-encryption", false, options("remove-originals", false, "output-prefix", "META-INF/frostfuscator/encrypted/", "seed", 0));
    }

    private static void commonProtection(ObfuscationConfig config, boolean enabled) {
        set(config, "watermark", enabled, options("owner", "unknown", "id", "change-me", "class-annotations", true, "string-field", true, "field-name", "__frost$watermark"));
        set(config, "integrity", enabled, options());
        set(config, "anti-debug", false, antiDebugOptions(false));
        set(config, "anti-decompiler", enabled, options());
        set(config, "junk-code", enabled, options("min-methods-per-class", 1, "max-methods-per-class", 2, "min-fields-per-class", 0, "max-fields-per-class", 1, "seed", 0));
        set(config, "fake-classes", false, fakeClassOptions(12, 8, 16, 2, 4));
        set(config, "inject-banner", false, options("text", "Protected by Frostfuscator", "copies", 1));
        set(config, "emoji-hell", false, options("copies", 3));
        set(config, "copypasta-injector", false, options("copies", 3));
        set(config, "fake-application", false, options("profiles", "minecraft-plugin,networking-stack,enterprise", "classes-per-profile", 3, "min-methods-per-class", 8, "max-methods-per-class", 24, "min-fields-per-class", 3, "max-fields-per-class", 10, "seed", 0));
        set(config, "chinese-mode", false, options("package-mode", "random", "package-prefix", "\u51b0\u971c/\u6df7\u6dc6\u5668", "rename-members", true, "inject-fun", true, "large-banners", true, "quotes", true, "inject-metadata", true, "inject-strings", true, "min-fun-members", 1, "max-fun-members", 3));
        set(config, "resource-compression", false, options("remove-originals", true, "output-prefix", "META-INF/frostfuscator/resources/"));
        set(config, "resource-encryption", false, options("remove-originals", false, "output-prefix", "META-INF/frostfuscator/encrypted/", "seed", 0));
        set(config, "bytecode-optimizer", enabled, options());
        set(config, "jar-shrinker", false, options());
        set(config, "statistics-report", enabled, options("format", "json", "output", "frost-report.json"));
    }

    private static Map<String, Object> antiDebugOptions(boolean processChecks) {
        return options(
                "method-name", "__frost$antiDebug",
                "coverage", "entrypoints",
                "max-guards-per-class", 2,
                "failure-action", "warn",
                "check-arguments", true,
                "check-debug-classes", true,
                "check-stack", true,
                "check-timing", true,
                "shared-helper", true,
                "timing-iterations", 1000000,
                "timing-threshold-ms", 80,
                "check-processes", processChecks
        );
    }

    private static Map<String, Object> stringSplittingOptions(int minimumFragments,
                                                              int maximumFragments,
                                                              int maximumFragmentLength,
                                                              int carrierClasses,
                                                              int decoysPerString,
                                                              int indirectionDepth) {
        return options(
                "min-length", 4,
                "min-fragments", minimumFragments,
                "max-fragments", maximumFragments,
                "max-fragment-length", maximumFragmentLength,
                "carrier-classes", carrierClasses,
                "indirection-depth", indirectionDepth,
                "decoys-per-string", decoysPerString,
                "encode-fragments", true,
                "preserve-reflection-strings", true,
                "max-strings-per-class", 256,
                "max-method-instructions", 6000,
                "max-output-method-instructions", 12000,
                "seed", 0
        );
    }

    private static Map<String, Object> mixedBooleanArithmeticOptions(int probability,
                                                                     int rounds,
                                                                     int maximumPerMethod,
                                                                     int maximumPerClass) {
        return options(
                "probability", probability,
                "rounds", rounds,
                "polynomial-degree", rounds > 1 ? 3 : 2,
                "zero-terms", rounds > 1 ? 2 : 1,
                "operations", "add,sub,mul,and,or,xor,neg",
                "conditionals", true,
                "switch-keys", true,
                "long-comparisons", true,
                "max-per-method", maximumPerMethod,
                "max-per-class", maximumPerClass,
                "max-method-instructions", 6000,
                "max-output-method-instructions", 12000,
                "include-synthetic", false,
                "seed", 0
        );
    }

    private static Map<String, Object> reflectionHidingOptions(int probability,
                                                               int maximumPerMethod,
                                                               int maximumPerClass) {
        return options(
                "probability", probability,
                "owner-prefixes", "java/io,java/net,java/nio/file,java/util/zip,java/util/jar",
                "excluded-owners", "java/io/PrintStream,java/io/Console",
                "max-per-method", maximumPerMethod,
                "max-per-class", maximumPerClass,
                "max-method-instructions", 6000,
                "include-synthetic", false,
                "seed", 0
        );
    }

    private static Map<String, Object> threadInterleavedOptions(int probability,
                                                                 int maximumPerMethod,
                                                                 int maximumPerClass) {
        return options(
                "probability", probability,
                "max-per-method", maximumPerMethod,
                "max-per-class", maximumPerClass,
                "min-branch-instructions", 3,
                "min-expression-instructions", 7,
                "max-expression-instructions", 96,
                "max-capture-slots", 16,
                "max-method-instructions", 2000,
                "max-output-method-instructions", 8000,
                "seed", 0
        );
    }

    private static Map<String, Object> flowObfuscationOptions(int predicateRate,
                                                              int maximumPredicates,
                                                              int flattenProbability,
                                                              int maximumBlocks,
                                                              int predicateCostBudget,
                                                              int maximumOutputInstructions) {
        boolean maximum = maximumBlocks >= 128;
        boolean strong = maximumBlocks >= 64;
        return options(
                "backend", "hybrid",
                "mode", "heavy",
                "exception-guards", true,
                "stack-noise", true,
                "scattered-predicates", true,
                "conditional-switch-rate", maximum ? 80 : strong ? 65 : 50,
                "max-conditional-switches-per-method", maximum ? 16 : strong ? 12 : 8,
                "interprocedural-seed-threading", true,
                "seed-threading-rate", maximum ? 70 : strong ? 50 : 30,
                "min-seeded-methods-per-class", maximum ? 3 : strong ? 2 : 1,
                "max-seeded-methods-per-class", maximum ? 16 : strong ? 12 : 8,
                "seed-source-preference", maximum ? 85 : strong ? 80 : 75,
                "flatten", true,
                "hybrid-ir-stack-normalization", true,
                "flatten-probability", flattenProbability,
                "flatten-min-blocks", 3,
                "flatten-max-blocks", maximumBlocks,
                "flatten-min-complexity", 8,
                "flatten-cost-budget", strong ? 768 : 384,
                "dispatcher-styles", maximum
                        ? "lookup,table,computed,nested,split"
                        : "lookup,nested,split",
                "partial-flattening-rate", maximum ? 20 : strong ? 30 : 45,
                "partial-region-rate", 55,
                "flatten-hot-loops", maximum,
                "state-reencode-rate", maximum ? 100 : strong ? 80 : 60,
                "fake-dispatcher-states", maximum ? 8 : strong ? 4 : 0,
                "block-clone-rate", maximum ? 50 : strong ? 30 : 0,
                "max-exception-handlers", 0,
                "predicate-rate", predicateRate,
                "max-predicates-per-method", maximumPredicates,
                "predicate-families", "arithmetic,bitwise,reversible,modular,lookup-table,stateful,argument-derived,interprocedural",
                "predicate-sources", "volatile,thread,environment,time",
                "predicate-cost-budget", predicateCostBudget,
                "predicate-camouflage-rate", maximum ? 55 : strong ? 40 : 25,
                "predicate-local-rate", maximum ? 45 : strong ? 35 : 25,
                "heavy-predicates-in-loops", maximum,
                "hot-loop-max-predicate-cost", 2,
                "volatile-predicate-state", true,
                "min-method-instructions", 12,
                "max-method-instructions", 5000,
                "max-output-method-instructions", maximumOutputInstructions,
                "include-synthetic", false,
                "seed", 0
        );
    }

    private static Map<String, Object> fakeClassOptions(int count, int minMethods, int maxMethods, int minFields, int maxFields) {
        return options(
                "priority", "pre-obfuscation",
                "count", count,
                "min-methods-per-class", minMethods,
                "max-methods-per-class", maxMethods,
                "min-fields-per-class", minFields,
                "max-fields-per-class", maxFields,
                "kind-ratio", "regular:70,interface:10,enum:10,inner:10",
                "placement", "package-mode",
                "naming", "dictionary",
                "custom-pattern", "Fake{index}",
                "package", "frost/junk",
                "seed", 0
        );
    }

    private static void set(ObfuscationConfig config, String name, boolean enabled, Map<String, Object> options) {
        TransformerConfig transformerConfig = config.getTransformers().computeIfAbsent(name, key -> new TransformerConfig());
        transformerConfig.setEnabled(enabled);
        transformerConfig.setDictionary(config.getDictionary());
        transformerConfig.setOptions(new LinkedHashMap<>(options));
    }

    private static Map<String, Object> options(Object... values) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < values.length; i += 2) {
            map.put(String.valueOf(values[i]), values[i + 1]);
        }
        return map;
    }
}
