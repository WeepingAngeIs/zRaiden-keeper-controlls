package dev.anya.raidkeeper.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** The four existing Raid Dens settings exposed by Keeper. No preset is applied here. */
public record KeeperValues(
        boolean enableSpawning,
        boolean canBreak,
        Map<String, Integer> spawnRates,
        Map<String, List<Double>> tierWeights
) {
    public static final int MAX_DIMENSIONS = 128;
    public static final int MAX_DIMENSION_ID_LENGTH = 128;
    public static final int MAX_SPAWN_RATE = 1_000_000;
    private static final Pattern DIMENSION_ID =
            Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");
    private static final List<Double> DEFAULT_WEIGHTS =
            List.of(9.0, 15.0, 25.0, 25.0, 20.0, 5.0, 1.0);

    public KeeperValues {
        if (spawnRates == null || tierWeights == null) {
            throw new IllegalArgumentException("Dimension maps are required.");
        }
        if (spawnRates.size() > MAX_DIMENSIONS || tierWeights.size() > MAX_DIMENSIONS) {
            throw new IllegalArgumentException("At most 128 dimensions may be configured.");
        }

        Map<String, Integer> rateCopy = new LinkedHashMap<>();
        Map<String, List<Double>> weightCopy = new LinkedHashMap<>();
        Set<String> dimensionIds = new HashSet<>();
        for (Map.Entry<String, Integer> entry : spawnRates.entrySet()) {
            String dimension = validateDimensionId(entry.getKey());
            Integer rate = entry.getValue();
            if (rate == null || rate < 0 || rate > MAX_SPAWN_RATE) {
                throw new IllegalArgumentException("Spawn rate for " + dimension
                        + " must be a whole number from 0 to 1000000.");
            }
            rateCopy.put(dimension, rate);
            dimensionIds.add(dimension);
        }
        for (Map.Entry<String, List<Double>> entry : tierWeights.entrySet()) {
            String dimension = validateDimensionId(entry.getKey());
            List<Double> weights = entry.getValue();
            if (weights == null || weights.size() != 7) {
                throw new IllegalArgumentException("Exactly seven tier weights are required for "
                        + dimension + ".");
            }
            double sum = 0.0;
            for (Double weight : weights) {
                if (weight == null || !Double.isFinite(weight) || weight < 0.0) {
                    throw new IllegalArgumentException("Tier weights for " + dimension
                            + " must be finite, nonnegative numbers.");
                }
                sum += weight;
            }
            if (!Double.isFinite(sum) || sum <= 0.0) {
                throw new IllegalArgumentException("Tier weights for " + dimension
                        + " must have a finite, positive total.");
            }
            weightCopy.put(dimension, List.copyOf(weights));
            dimensionIds.add(dimension);
        }
        if (dimensionIds.size() > MAX_DIMENSIONS) {
            throw new IllegalArgumentException("At most 128 dimensions may be configured.");
        }
        spawnRates = Collections.unmodifiableMap(rateCopy);
        tierWeights = Collections.unmodifiableMap(weightCopy);
    }

    /** Validates syntax only. Absent optional dimensions remain valid, dormant entries. */
    public static String validateDimensionId(String id) {
        if (id == null || id.length() > MAX_DIMENSION_ID_LENGTH
                || !DIMENSION_ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Use a namespaced dimension ID, such as minecraft:the_end"
                    + " (maximum 128 characters).");
        }
        return id;
    }

    /** Native 0.14.2 constructor weights and empty-cache-map fallback. */
    public static List<Double> defaultsWeights() {
        return DEFAULT_WEIGHTS;
    }

    /**
     * Mirrors the native 0.14.2 cache's in-memory fallback without adding an explicit setting.
     * Pass effective native values for display; raw file omissions still inherit constructor defaults.
     */
    public List<Double> effectiveTierWeights(String dimension) {
        List<Double> explicit = tierWeights.get(dimension);
        if (explicit != null) return explicit;
        List<Double> overworld = tierWeights.get("minecraft:overworld");
        if (overworld != null) return overworld;
        return tierWeights.isEmpty() ? DEFAULT_WEIGHTS : tierWeights.values().iterator().next();
    }

    /** Native Jankson loading keeps constructor map defaults and inserts stored overrides. */
    public KeeperValues withNativeMapDefaults(KeeperValues defaults) {
        Map<String, Integer> rates = new HashMap<>(defaults.spawnRates());
        rates.putAll(spawnRates);
        Map<String, List<Double>> weights = new HashMap<>(defaults.tierWeights());
        weights.putAll(tierWeights);
        return new KeeperValues(enableSpawning, canBreak, rates, weights);
    }

    /** Stored tier-entry order is tracked conservatively when detecting unapplied file edits. */
    public boolean sameStoredControls(KeeperValues other) {
        return other != null && equals(other)
                && new ArrayList<>(tierWeights.keySet()).equals(new ArrayList<>(other.tierWeights.keySet()));
    }

    /** Accepts a packet/snapshot object; unrelated envelope fields such as revision are ignored. */
    public static KeeperValues fromJson(JsonObject json) {
        if (json == null) throw new IllegalArgumentException("Settings are required.");
        boolean spawning = booleanValue(json, "enableSpawning");
        boolean breakable = booleanValue(json, "canBreak");
        Map<String, Integer> rates = readRates(objectValue(json, "spawnRates"));
        Map<String, List<Double>> weights = readWeights(objectValue(json, "tierWeights"));
        return new KeeperValues(spawning, breakable, rates, weights);
    }

    /** Reads the existing native fields without supplying defaults for missing fields. */
    public static KeeperValues fromNativeJson(JsonObject json) {
        if (json == null) throw new IllegalArgumentException("Raid Dens settings are required.");
        return new KeeperValues(booleanValue(json, "enable_spawning"),
                booleanValue(json, "can_break"),
                readRates(objectValue(json, "dimension_spawn_rate")),
                readWeights(objectValue(json, "dimension_tier_weights")));
    }

    public JsonObject toJson() {
        JsonObject result = new JsonObject();
        result.addProperty("enableSpawning", enableSpawning);
        result.addProperty("canBreak", canBreak);
        result.add("spawnRates", ratesJson());
        result.add("tierWeights", weightsJson());
        return result;
    }

    public JsonObject toNativeJson() {
        JsonObject result = new JsonObject();
        result.addProperty("enable_spawning", enableSpawning);
        result.addProperty("can_break", canBreak);
        result.add("dimension_spawn_rate", ratesJson());
        result.add("dimension_tier_weights", weightsJson());
        return result;
    }

    private JsonObject ratesJson() {
        JsonObject result = new JsonObject();
        spawnRates.forEach(result::addProperty);
        return result;
    }

    private JsonObject weightsJson() {
        JsonObject result = new JsonObject();
        tierWeights.forEach((dimension, weights) -> {
            JsonArray values = new JsonArray();
            weights.forEach(values::add);
            result.add(dimension, values);
        });
        return result;
    }

    private static Map<String, Integer> readRates(JsonObject json) {
        if (json.size() > MAX_DIMENSIONS) {
            throw new IllegalArgumentException("At most 128 dimensions may be configured.");
        }
        Map<String, Integer> rates = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
            String dimension = validateDimensionId(entry.getKey());
            JsonPrimitive primitive = numberValue(entry.getValue(), "Spawn rate for " + dimension);
            try {
                rates.put(dimension, new BigDecimal(primitive.getAsString()).intValueExact());
            } catch (ArithmeticException | NumberFormatException exception) {
                throw new IllegalArgumentException("Spawn rate for " + dimension
                        + " must be a whole number from 0 to 1000000.");
            }
        }
        return rates;
    }

    private static Map<String, List<Double>> readWeights(JsonObject json) {
        if (json.size() > MAX_DIMENSIONS) {
            throw new IllegalArgumentException("At most 128 dimensions may be configured.");
        }
        Map<String, List<Double>> result = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
            String dimension = validateDimensionId(entry.getKey());
            JsonElement element = entry.getValue();
            if (!element.isJsonArray() || element.getAsJsonArray().size() != 7) {
                throw new IllegalArgumentException("Exactly seven tier weights are required for "
                        + dimension + ".");
            }
            List<Double> weights = new ArrayList<>(7);
            for (JsonElement value : element.getAsJsonArray()) {
                JsonPrimitive primitive = numberValue(value, "Tier weight for " + dimension);
                try {
                    weights.add(primitive.getAsDouble());
                } catch (NumberFormatException exception) {
                    throw new IllegalArgumentException("Tier weights for " + dimension
                            + " must be finite, nonnegative numbers.");
                }
            }
            result.put(dimension, weights);
        }
        return result;
    }

    private static JsonPrimitive numberValue(JsonElement value, String label) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(label + " must be a number.");
        }
        return value.getAsJsonPrimitive();
    }

    private static boolean booleanValue(JsonObject object, String name) {
        JsonElement value = object.get(name);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException(name + " must be true or false.");
        }
        return value.getAsBoolean();
    }

    private static JsonObject objectValue(JsonObject object, String name) {
        JsonElement value = object.get(name);
        if (value == null || !value.isJsonObject()) {
            throw new IllegalArgumentException(name + " must be a dimension map.");
        }
        return value.getAsJsonObject();
    }
}
