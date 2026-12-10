package dev.anya.raidkeeper.config;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KeeperValuesTest {
    private static final String OVERWORLD = "minecraft:overworld";

    @Test
    void absentOptionalDimensionsAndExplicitDisabledEntriesSurviveRoundTrip() {
        Map<String, Integer> rates = new LinkedHashMap<>();
        rates.put(OVERWORLD, 256);
        rates.put("aether:the_aether", 512);
        rates.put("eternal_starlight:starlight", 0);
        KeeperValues original = new KeeperValues(true, false, rates,
                Map.of("aether:the_aether", List.of(1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)));

        KeeperValues packet = KeeperValues.fromJson(original.toJson());
        KeeperValues nativeValues = KeeperValues.fromNativeJson(original.toNativeJson());

        assertEquals(original, packet);
        assertEquals(original, nativeValues);
        assertFalse(packet.spawnRates().containsKey("minecraft:the_end"));
        assertEquals(0, packet.spawnRates().get("eternal_starlight:starlight").intValue());
        assertFalse(packet.tierWeights().containsKey(OVERWORLD));
    }

    @Test
    void emptyMapsStayEmptyInsteadOfReceivingAPreset() {
        KeeperValues values = new KeeperValues(false, true, Map.of(), Map.of());
        KeeperValues reloaded = KeeperValues.fromNativeJson(values.toNativeJson());

        assertEquals(values, reloaded);
        assertTrue(reloaded.spawnRates().isEmpty());
        assertTrue(reloaded.tierWeights().isEmpty());
        assertEquals(List.of(9.0, 15.0, 25.0, 25.0, 20.0, 5.0, 1.0), KeeperValues.defaultsWeights());
        assertEquals(KeeperValues.defaultsWeights(), reloaded.effectiveTierWeights("minecraft:the_end"));
        assertTrue(reloaded.tierWeights().isEmpty(), "Reading the display fallback must not create a setting");
    }

    @Test
    void nativeFallbackIgnoresOtherDimensionOverrides() {
        List<Double> overworld = List.of(0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0);
        List<Double> end = List.of(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0);
        KeeperValues values = new KeeperValues(true, true, Map.of(),
                Map.of(OVERWORLD, overworld, "minecraft:the_end", end));

        assertEquals(end, values.effectiveTierWeights("minecraft:the_end"));
        assertEquals(overworld, values.effectiveTierWeights(OVERWORLD));
        assertEquals(KeeperValues.defaultsWeights(), values.effectiveTierWeights("aether:the_aether"));
        assertFalse(values.tierWeights().containsKey("aether:the_aether"));
    }

    @Test
    void missingDimensionsUseConstantsRegardlessOfMapOrder() {
        List<Double> first = List.of(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0);
        List<Double> second = List.of(0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0);
        Map<String, List<Double>> weights = new LinkedHashMap<>();
        weights.put("minecraft:the_end", first);
        weights.put("aether:the_aether", second);
        KeeperValues original = new KeeperValues(true, true, Map.of(), weights);
        KeeperValues roundTrip = KeeperValues.fromNativeJson(original.toNativeJson());

        assertEquals(KeeperValues.defaultsWeights(), roundTrip.effectiveTierWeights(OVERWORLD));
        assertEquals(KeeperValues.defaultsWeights(), roundTrip.effectiveTierWeights("eternal_starlight:starlight"));
        assertEquals(second, roundTrip.effectiveTierWeights("aether:the_aether"));
        assertEquals(List.of("minecraft:the_end", "aether:the_aether"),
                new ArrayList<>(roundTrip.tierWeights().keySet()));
        assertFalse(roundTrip.tierWeights().containsKey(OVERWORLD));
    }

    @Test
    void nativeMapLoadingRetainsConstructorDefaultsAlongsideRawOverrides() {
        List<Double> end = List.of(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0);
        KeeperValues defaults = new KeeperValues(true, true, Map.of(OVERWORLD, 256),
                Map.of(OVERWORLD, KeeperValues.defaultsWeights()));
        KeeperValues raw = new KeeperValues(false, false, Map.of("minecraft:the_end", 0),
                Map.of("minecraft:the_end", end));

        KeeperValues effective = raw.withNativeMapDefaults(defaults);

        assertEquals(Map.of(OVERWORLD, 256, "minecraft:the_end", 0), effective.spawnRates());
        assertEquals(KeeperValues.defaultsWeights(), effective.effectiveTierWeights(OVERWORLD));
        assertEquals(KeeperValues.defaultsWeights(), effective.effectiveTierWeights("aether:the_aether"));
        assertEquals(end, effective.effectiveTierWeights("minecraft:the_end"));
        assertFalse(effective.enableSpawning());
        assertFalse(effective.canBreak());
        assertFalse(raw.spawnRates().containsKey(OVERWORLD));
        assertFalse(raw.tierWeights().containsKey(OVERWORLD));

        KeeperValues explicitDisabled = new KeeperValues(true, true, Map.of(OVERWORLD, 0),
                Map.of(OVERWORLD, end));
        assertEquals(explicitDisabled, explicitDisabled.withNativeMapDefaults(defaults));
    }

    @Test
    void rawTierOrderChangesRequireReloadEvenWhenEffectiveMapValuesAgree() {
        Map<String, List<Double>> first = new LinkedHashMap<>();
        first.put("minecraft:the_end", KeeperValues.defaultsWeights());
        first.put("aether:the_aether", List.of(0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0));
        Map<String, List<Double>> reversed = new LinkedHashMap<>();
        reversed.put("aether:the_aether", first.get("aether:the_aether"));
        reversed.put("minecraft:the_end", first.get("minecraft:the_end"));
        KeeperValues accepted = new KeeperValues(true, true, Map.of(), first);
        KeeperValues edited = new KeeperValues(true, true, Map.of(), reversed);

        assertEquals(accepted, edited, "Native map value equality does not depend on iteration order");
        assertFalse(accepted.sameStoredControls(edited));
        assertTrue(accepted.sameStoredControls(KeeperValues.fromNativeJson(accepted.toNativeJson())));
        assertFalse(accepted.sameStoredControls(null));
        KeeperValues defaults = new KeeperValues(true, true, Map.of(OVERWORLD, 256),
                Map.of(OVERWORLD, KeeperValues.defaultsWeights()));
        assertEquals(accepted.withNativeMapDefaults(defaults), edited.withNativeMapDefaults(defaults));

        Map<String, Integer> rates = new LinkedHashMap<>();
        rates.put(OVERWORLD, 256);
        rates.put("minecraft:the_end", 0);
        Map<String, Integer> reversedRates = new LinkedHashMap<>();
        reversedRates.put("minecraft:the_end", 0);
        reversedRates.put(OVERWORLD, 256);
        assertTrue(new KeeperValues(true, true, rates, first).sameStoredControls(
                new KeeperValues(true, true, reversedRates, first)),
                "Spawn-rate entry order has no native selection semantics");
    }

    @Test
    void settingsAreDeeplyImmutableAcrossWorldGenerationReaders() {
        List<Double> originalWeights = new ArrayList<>(KeeperValues.defaultsWeights());
        Map<String, Integer> originalRates = new LinkedHashMap<>(Map.of(OVERWORLD, 256));
        Map<String, List<Double>> originalWeightMap = new LinkedHashMap<>(Map.of(OVERWORLD, originalWeights));
        KeeperValues values = new KeeperValues(true, true, originalRates, originalWeightMap);

        originalRates.put(OVERWORLD, 1);
        originalWeights.set(0, 100.0);
        originalWeightMap.clear();

        assertEquals(256, values.spawnRates().get(OVERWORLD).intValue());
        assertEquals(KeeperValues.defaultsWeights(), values.tierWeights().get(OVERWORLD));
        assertThrows(UnsupportedOperationException.class, () -> values.spawnRates().put(OVERWORLD, 1));
        assertThrows(UnsupportedOperationException.class, () -> values.tierWeights().clear());
        assertThrows(UnsupportedOperationException.class, () -> values.tierWeights().get(OVERWORLD).set(0, 2.0));
    }

    @Test
    void malformedDimensionIdsAreRejectedWithoutRegistryLookups() {
        for (String id : List.of("the_end", "Minecraft:the_end", "minecraft:", ":the_end",
                "minecraft:the end", "minecraft:the_end\n", "minecraft:a:b", "minecraft:" + "a".repeat(119))) {
            assertThrows(IllegalArgumentException.class,
                    () -> new KeeperValues(true, true, Map.of(id, 256), Map.of()), id);
        }
        assertEquals("optional_mod:some/path", KeeperValues.validateDimensionId("optional_mod:some/path"));
        assertEquals("m:" + "a".repeat(126), KeeperValues.validateDimensionId("m:" + "a".repeat(126)));
    }

    @Test
    void ratesRejectNegativeOversizedFractionalAndStringInput() {
        for (String rate : List.of("-1", "1000001", "1.5", "2147483648", "1e10000", "\"256\"", "null", "true")) {
            JsonObject json = packetWithRates("{\"minecraft:overworld\":" + rate + "}");
            assertThrows(IllegalArgumentException.class, () -> KeeperValues.fromJson(json), rate);
        }
        assertEquals(0, KeeperValues.fromJson(packetWithRates("{\"minecraft:overworld\":0}"))
                .spawnRates().get(OVERWORLD).intValue());
        assertEquals(1_000_000, KeeperValues.fromJson(packetWithRates("{\"minecraft:overworld\":1000000}"))
                .spawnRates().get(OVERWORLD).intValue());
    }

    @Test
    void invalidWeightsCannotReachNativeWeightedSelection() {
        List<List<Double>> invalid = List.of(
                List.of(1.0),
                List.of(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0),
                List.of(-1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0),
                List.of(Double.NaN, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0),
                List.of(Double.POSITIVE_INFINITY, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0),
                List.of(Double.MAX_VALUE, Double.MAX_VALUE, 0.0, 0.0, 0.0, 0.0, 0.0)
        );
        for (List<Double> weights : invalid) {
            assertThrows(IllegalArgumentException.class,
                    () -> new KeeperValues(true, true, Map.of(), Map.of(OVERWORLD, weights)), weights.toString());
        }
        KeeperValues oneTier = new KeeperValues(true, true, Map.of(),
                Map.of(OVERWORLD, List.of(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0)));
        assertEquals(1.0, oneTier.tierWeights().get(OVERWORLD).get(6).doubleValue());
    }

    @Test
    void nullValuesAndImplicitBooleanCoercionAreRejected() {
        Map<String, Integer> nullRate = new LinkedHashMap<>();
        nullRate.put(OVERWORLD, null);
        List<Double> nullWeight = new ArrayList<>(KeeperValues.defaultsWeights());
        nullWeight.set(3, null);

        assertThrows(IllegalArgumentException.class, () -> new KeeperValues(true, true, nullRate, Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new KeeperValues(true, true, Map.of(), Map.of(OVERWORLD, nullWeight)));
        assertThrows(IllegalArgumentException.class, () -> new KeeperValues(true, true, null, Map.of()));
        JsonObject packet = packetWithRates("{}");
        packet.addProperty("enableSpawning", "true");
        assertThrows(IllegalArgumentException.class, () -> KeeperValues.fromJson(packet));
        packet.remove("enableSpawning");
        assertThrows(IllegalArgumentException.class, () -> KeeperValues.fromJson(packet));
    }

    @Test
    void dimensionCapAppliesToTheUnionOfBothMaps() {
        Map<String, Integer> rates = new LinkedHashMap<>();
        for (int i = 0; i < 128; i++) rates.put("test:dimension_" + i, 256);
        new KeeperValues(true, true, rates, Map.of("test:dimension_0", KeeperValues.defaultsWeights()));

        assertThrows(IllegalArgumentException.class, () -> new KeeperValues(true, true, rates,
                Map.of("test:extra", KeeperValues.defaultsWeights())));
        rates.put("test:extra", 256);
        assertThrows(IllegalArgumentException.class, () -> new KeeperValues(true, true, rates, Map.of()));
    }

    @Test
    void nativeMissingFieldsNeverSilentlyUseDefaults() {
        JsonObject nativeValues = new KeeperValues(true, true, Map.of(), Map.of()).toNativeJson();
        nativeValues.remove("dimension_tier_weights");
        assertThrows(IllegalArgumentException.class, () -> KeeperValues.fromNativeJson(nativeValues));
    }

    private static JsonObject packetWithRates(String rates) {
        return JsonParser.parseString("{\"enableSpawning\":true,\"canBreak\":true,\"spawnRates\":"
                + rates + ",\"tierWeights\":{}}").getAsJsonObject();
    }
}
