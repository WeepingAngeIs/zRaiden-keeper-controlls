package dev.anya.raidkeeper.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.necro.raid.dens.common.data.raid.RaidTier;
import com.necro.raid.dens.common.data.raid.RaidType;
import dev.anya.raidkeeper.server.KeeperService;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.BlockStateConfiguration;

import java.util.Arrays;

/** Passive only: never places a block, consumes RNG, changes a return value or
 * replaces the upstream generator. Scope is one pre-existing synthetic dimension. */
public final class DimensionGenerationObservation {
    public static final String DIMENSION = "raidkeeper_tests:noise_probe";
    private static final ThreadLocal<Attempt> CURRENT = new ThreadLocal<>();
    private static Window active;
    private DimensionGenerationObservation() {}

    public static synchronized void begin(String mode, ServerLevel level, int x, int z, int limit) {
        require("true".equals(System.getenv("GITHUB_ACTIONS")) && "github-hosted".equals(System.getenv("RUNNER_ENVIRONMENT"))
                && "dimension-boundary".equals(System.getProperty("raidkeeper.gametest.phase")), "Hosted isolated dimension phase only");
        require(active == null && level.dimension().location().toString().equals(DIMENSION), "Unexpected observation dimension/window");
        active = new Window(mode, x, z, (limit + 7) / 8);
    }

    public static synchronized void enter(FeaturePlaceContext<BlockStateConfiguration> context) {
        if (active == null || !context.level().getLevel().dimension().location().toString().equals(DIMENSION)) return;
        int x = context.origin().getX() >> 4, z = context.origin().getZ() >> 4;
        if (x < active.x || x >= active.x + 8 || z < active.z || z >= active.z + active.rows) return;
        require(CURRENT.get() == null, "Unexpected nested native feature call");
        require(active.attempts.size() < 8192, "Native observation limit exceeded");
        var config = KeeperService.configuration();
        JsonObject data = new JsonObject();
        data.addProperty("dimension", DIMENSION); data.addProperty("mode", active.mode);
        data.addProperty("origin_x", context.origin().getX()); data.addProperty("origin_y", context.origin().getY()); data.addProperty("origin_z", context.origin().getZ());
        data.addProperty("worldgen_level_class", context.level().getClass().getName());
        data.addProperty("native_biome_decoration_context", context.level() instanceof net.minecraft.server.level.WorldGenRegion);
        data.addProperty("global_generation_enabled", config.enable_spawning);
        data.addProperty("dimension_rate", config.dimension_spawn_rate.getOrDefault(DIMENSION, 0));
        data.addProperty("native_tier_available", Arrays.stream(RaidTier.values()).anyMatch(RaidTier::isPresent));
        data.addProperty("native_type_available", Arrays.stream(RaidType.values()).anyMatch(RaidType::isPresent));
        data.addProperty("random_rate_gate_reached", false);
        data.addProperty("native_return_observed", false);
        active.attempts.add(data); active.inFlight++;
        CURRENT.set(new Attempt(active, context, data));
    }

    public static synchronized void randomGate(FeaturePlaceContext<BlockStateConfiguration> context) {
        Attempt attempt = CURRENT.get();
        if (attempt == null) return;
        require(attempt.context == context, "Native context changed before random gate");
        // Observe immediately before native getRandom/nextInt. Do not call RNG ourselves.
        attempt.data.addProperty("random_rate_gate_reached", true);
    }

    public static synchronized void returned(FeaturePlaceContext<BlockStateConfiguration> context, boolean result) {
        Attempt attempt = CURRENT.get();
        if (attempt == null) return;
        require(attempt.context == context, "Native context changed at return");
        attempt.data.addProperty("native_return_observed", true);
        attempt.data.addProperty("native_placed", result);
        attempt.window.inFlight--; CURRENT.remove();
    }

    public static synchronized JsonObject finish() {
        require(active != null && active.inFlight == 0, "Native feature observations have not settled");
        JsonObject result = new JsonObject();
        result.addProperty("mode", active.mode); result.addProperty("dimension", DIMENSION);
        result.addProperty("first_chunk_x", active.x); result.addProperty("first_chunk_z", active.z);
        result.addProperty("window_width_chunks", 8); result.addProperty("window_rows", active.rows);
        result.addProperty("scope", "Passive native feature calls in the fresh requested footprint; FULL-chunk dependencies may also decorate neighboring target chunks. No direct configured/placed feature invocation, RNG consumption or result override.");
        result.add("attempts", active.attempts.deepCopy());
        int returned = 0, random = 0, placed = 0, eligible = 0;
        for (var value : active.attempts) {
            JsonObject a = value.getAsJsonObject();
            if (a.get("native_return_observed").getAsBoolean()) returned++;
            if (a.get("random_rate_gate_reached").getAsBoolean()) random++;
            if (a.has("native_placed") && a.get("native_placed").getAsBoolean()) placed++;
            if (a.get("native_biome_decoration_context").getAsBoolean() && a.get("global_generation_enabled").getAsBoolean()
                    && a.get("native_tier_available").getAsBoolean() && a.get("native_type_available").getAsBoolean()) eligible++;
        }
        result.addProperty("entries", active.attempts.size()); result.addProperty("returns", returned);
        result.addProperty("eligible_before_dimension_gate", eligible); result.addProperty("random_gate_entries", random);
        result.addProperty("native_successes", placed); result.addProperty("in_flight", active.inFlight);
        active = null; return result;
    }

    public static synchronized void stop() { active = null; }
    private static void require(boolean condition,String message) { if (!condition) throw new IllegalStateException(message); }
    private record Attempt(Window window, FeaturePlaceContext<BlockStateConfiguration> context, JsonObject data) {}
    private static final class Window {
        final String mode; final int x,z,rows; final JsonArray attempts = new JsonArray(); int inFlight;
        Window(String mode,int x,int z,int rows) { this.mode=mode; this.x=x; this.z=z; this.rows=rows; }
    }
}
