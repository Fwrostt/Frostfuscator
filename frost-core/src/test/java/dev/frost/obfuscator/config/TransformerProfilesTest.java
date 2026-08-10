package dev.frost.obfuscator.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TransformerProfilesTest {
    @ParameterizedTest
    @ValueSource(strings = {"basic"})
    void basicProfileUsesCompactFlowProtectionWithoutClassStateBloat(String profile) {
        ObfuscationConfig config = new ObfuscationConfig();

        TransformerProfiles.apply(config, profile);

        var flow = config.getTransformerConfig("flow-obfuscation");
        assertTrue(flow.isEnabled());
        assertEquals("hybrid", flow.getOption("backend", ""));
        assertEquals("lite", flow.getOption("mode", ""));
        assertFalse(flow.getOptionBoolean("volatile-predicate-state", true));
        assertTrue(flow.getOptionBoolean("flatten", false));
        assertTrue(flow.getOptionBoolean("compact-flattening", false));
        assertEquals(1, flow.getOptionInt("max-flattened-methods-per-class", 0));
        assertFalse(flow.getOptionBoolean("hybrid-ir-stack-normalization", true));
        assertTrue(flow.getOptionBoolean("compact-state-codec", false));
        assertTrue(flow.getOptionBoolean("compact-live-state-alias", false));
        assertEquals(0, flow.getOptionInt("fake-dispatcher-states", -1));
        assertEquals(0, flow.getOptionInt("block-clone-rate", -1));
        assertFalse(flow.getOptionBoolean("exception-guards", true));
        assertTrue(flow.getOptionBoolean("scattered-predicates", false));
        assertTrue(flow.getOptionInt("conditional-switch-rate", 0) > 0);
        assertEquals(2, flow.getOptionInt("max-conditional-switches-per-method", 0));
        assertTrue(flow.getOptionBoolean("interprocedural-seed-threading", false));
        assertEquals(1, flow.getOptionInt("min-seeded-methods-per-class", 0));
        assertEquals(4, flow.getOptionInt("max-seeded-methods-per-class", 0));
    }

    @ParameterizedTest
    @ValueSource(strings = {"balanced", "strong", "maximum"})
    void productionProfilesUseOneStrongFlowLayerWithoutRedundantSsaRoundTrips(String profile) {
        ObfuscationConfig config = new ObfuscationConfig();

        TransformerProfiles.apply(config, profile);

        assertTrue(config.getTransformerConfig("flow-obfuscation").isEnabled());
        assertEquals("hybrid", config.getTransformerConfig("flow-obfuscation")
                .getOption("backend", ""));
        assertTrue(config.getTransformerConfig("flow-obfuscation")
                .getOptionBoolean("hybrid-ir-stack-normalization", false));
        assertFalse(config.getTransformerConfig("flow-condition").isEnabled());
        assertFalse(config.getTransformerConfig("flow-exception").isEnabled());
        assertFalse(config.getTransformerConfig("flow-switch").isEnabled());
        assertFalse(config.getTransformerConfig("control-flow-shuffling").isEnabled());
        assertFalse(config.getTransformerConfig("thread-interleaved-flow").isEnabled(),
                "Production presets must not schedule common-pool tasks inside game methods");
        assertTrue(config.getTransformerConfig("flow-obfuscation")
                .getOptionBoolean("interprocedural-seed-threading", false));
        assertTrue(config.getTransformerConfig("flow-obfuscation")
                .getOptionInt("min-seeded-methods-per-class", 0) > 0);
    }

    @Test
    void balancedSpendsFlowBudgetOnLiveDispatcherTopologyInsteadOfDeadDecoys() {
        ObfuscationConfig config = new ObfuscationConfig();
        TransformerProfiles.apply(config, "balanced");

        var flow = config.getTransformerConfig("flow-obfuscation");
        assertEquals("lookup,nested,split", flow.getOption("dispatcher-styles", ""));
        assertEquals(0, flow.getOptionInt("fake-dispatcher-states", -1));
        assertEquals(0, flow.getOptionInt("block-clone-rate", -1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"strong", "maximum"})
    void antiDebugProfilesCannotTerminateOrPollEveryGameMethod(String profile) {
        ObfuscationConfig config = new ObfuscationConfig();

        TransformerProfiles.apply(config, profile);

        var antiDebug = config.getTransformerConfig("anti-debug");
        assertTrue(antiDebug.isEnabled());
        assertEquals("entrypoints", antiDebug.getOption("coverage", ""));
        assertEquals("warn", antiDebug.getOption("failure-action", ""));
        assertEquals(2, antiDebug.getOptionInt("max-guards-per-class", 0));
        assertFalse(antiDebug.getOptionBoolean("check-processes", true),
                "Production profiles must not enumerate or interfere with unrelated game processes");
    }

    @ParameterizedTest
    @ValueSource(strings = {"strong", "maximum"})
    void condyProfilesDoNotMultiplyStringsThroughASecondSplittingLayer(String profile) {
        ObfuscationConfig config = new ObfuscationConfig();
        TransformerProfiles.apply(config, profile);

        assertEquals("condy", config.getTransformerConfig("string-encryption")
                .getOption("mode", ""));
        assertFalse(config.getTransformerConfig("string-splitting").isEnabled());
        assertTrue(config.getTransformerConfig("flow-obfuscation")
                .getOptionInt("max-predicates-per-method", 0) <= 20);
        assertTrue(config.getTransformerConfig("flow-obfuscation")
                .getOptionInt("max-conditional-switches-per-method", 0) <= 16);
    }

    @Test
    void maximumKeepsNonTransparentResourceAndMultiplicativeDecoyTransformsOptIn() {
        ObfuscationConfig config = new ObfuscationConfig();
        TransformerProfiles.apply(config, "maximum");

        assertEquals("condy", config.getTransformerConfig("string-encryption").getOption("mode", ""));
        assertFalse(config.getTransformerConfig("fake-classes").isEnabled());
        assertFalse(config.getTransformerConfig("resource-compression").isEnabled());
        assertFalse(config.getTransformerConfig("resource-encryption").isEnabled());
        assertFalse(config.getTransformerConfig("resource-compression")
                .getOptionBoolean("remove-originals", true));
    }
}
