package dev.anya.raidkeeper.gametest;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.necro.raid.dens.common.data.raid.RaidTier;
import dev.anya.raidkeeper.config.Json5Patcher;
import dev.anya.raidkeeper.config.KeeperValues;
import dev.anya.raidkeeper.server.KeeperService;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Exercises the real 0.14.2 cached selector. This class is never in the production JAR. */
final class NativeTierCacheFixture {
    private static final String OVERWORLD = "minecraft:overworld";
    private static final String END = "minecraft:the_end";
    private static final String ABSENT = "raidkeeper_tests:absent_dimension";
    private static final List<Double> ONLY_TWO = List.of(0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0);
    private static final List<Double> ONLY_FOUR = List.of(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0);

    private NativeTierCacheFixture() {}

    static String verify(MinecraftServer server, ServerLevel overworld, ServerLevel end) throws Exception {
        KeeperValues originalEffective = KeeperService.values();
        KeeperValues originalRaw = KeeperService.storedValues();
        Path path = KeeperService.configPath();
        byte[] originalBytes = Files.readAllBytes(path);
        long concurrentReads;
        try {
            KeeperValues inherited = controls(originalRaw, Map.of(OVERWORLD, ONLY_TWO));
            KeeperService.apply(server, inherited, KeeperService.revision());
            assertSelected(end, RaidTier.TIER_TWO);
            assertMissingDimension(RaidTier.TIER_TWO);
            assertSnapshotWeights(server, END, ONLY_TWO, false);

            Map<String, List<Double>> ordered = new LinkedHashMap<>();
            ordered.put(END, ONLY_FOUR);
            ordered.put(ABSENT, ONLY_TWO);
            KeeperValues externallyEdited = new KeeperValues(originalRaw.enableSpawning(), originalRaw.canBreak(),
                    Map.of(END, 0, ABSENT, 23), ordered);
            String externalText = Json5Patcher.patch(Files.readString(path, StandardCharsets.UTF_8), externallyEdited);
            Files.writeString(path, externalText, StandardCharsets.UTF_8);
            KeeperService.reload(server);
            require(externallyEdited.sameStoredControls(KeeperService.storedValues()),
                    "Explicit reload did not retain the raw stored overrides");
            require(Files.readString(path, StandardCharsets.UTF_8).equals(externalText),
                    "Explicit reload must not serialize native defaults back into the stored file");
            require(KeeperService.values().spawnRates().get(OVERWORLD) == 256,
                    "Omitting Overworld must retain the native constructor's spawn-rate default");
            require(KeeperService.values().tierWeights().get(OVERWORLD).equals(KeeperValues.defaultsWeights()),
                    "Omitting Overworld must retain the native constructor's tier weights");
            require(RaidTier.TIER_TWO.getWeight(overworld) == 15.0
                            && RaidTier.TIER_FOUR.getWeight(overworld) == 25.0,
                    "The native cache retained an earlier single-tier override instead of constructor defaults");
            assertSelected(end, RaidTier.TIER_FOUR);
            assertSnapshotWeights(server, OVERWORLD, KeeperValues.defaultsWeights(), false);
            assertSnapshotWeights(server, END, ONLY_FOUR, true);
            assertOmittedOverworldSnapshot(server);
            require(RaidTier.getWeightedRandom(RandomSource.create(810L), ABSENT) == RaidTier.TIER_TWO,
                    "An explicit optional-dimension entry must retain its own native weights");
            concurrentReads = verifyConcurrentRefresh();
            verifyOrderOnlyEdit(server, path, externallyEdited);

            KeeperService.apply(server, inherited, KeeperService.revision());
            assertSelected(end, RaidTier.TIER_TWO);
            assertMissingDimension(RaidTier.TIER_TWO);
        } finally {
            Files.write(path, originalBytes);
            KeeperService.reload(server);
            require(KeeperService.values().equals(originalEffective),
                    "Tier cache fixture did not restore original effective controls");
            require(KeeperService.storedValues().sameStoredControls(originalRaw),
                    "Tier cache fixture did not restore original stored overrides");
            require(java.util.Arrays.equals(Files.readAllBytes(path), originalBytes),
                    "Tier cache fixture did not restore original file bytes");
        }
        return "Actual 0.14.2 native selector/getWeight and server snapshot followed the configured Overworld fallback, "
                + "then inherited the native constructor's Overworld defaults when raw overrides omitted it. "
                + "Explicit reload retained raw file bytes; an order-only external tier edit rejected save until reload. "
                + "A separate reader completed " + concurrentReads
                + " native selections alongside 256 native cache rebuilds without a partial/empty-cache result. "
                + "A later apply refreshed the native cache again; original file bytes and controls were restored. "
                + "Fresh-JVM native load-then-save normalization is checked separately by the restart fixture.";
    }

    private static KeeperValues controls(KeeperValues original, Map<String, List<Double>> weights) {
        return new KeeperValues(original.enableSpawning(), original.canBreak(), original.spawnRates(), weights);
    }

    private static void assertSelected(ServerLevel level, RaidTier expected) {
        RandomSource random = RandomSource.create(91023L);
        for (int i = 0; i < 128; i++) {
            require(RaidTier.getWeightedRandom(random, level) == expected,
                    "Native cached selector retained stale or incorrect weights in " + level.dimension().location());
        }
        require(expected.getWeight(level) == 1.0, "Native getWeight did not reflect the current cached value");
    }

    private static void assertMissingDimension(RaidTier expected) {
        RandomSource random = RandomSource.create(882L);
        for (int i = 0; i < 128; i++) {
            require(RaidTier.getWeightedRandom(random, ABSENT) == expected,
                    "A missing native dimension did not inherit the Overworld cache");
        }
    }

    private static void assertSnapshotWeights(MinecraftServer server, String dimension, List<Double> expected,
                                              boolean explicit) throws Exception {
        JsonObject snapshot = KeeperService.snapshot(server, "Native tier fallback verification", false);
        JsonObject row = dimensionRow(snapshot, dimension);
        require(row.get("weightsExplicit").getAsBoolean() == explicit,
                "Snapshot confused a stored override with a native fallback");
        for (int i = 0; i < 7; i++) {
            require(row.getAsJsonArray("weights").get(i).getAsDouble() == expected.get(i),
                    "Server snapshot disagrees with the effective native fallback");
        }
    }

    private static void assertOmittedOverworldSnapshot(MinecraftServer server) throws Exception {
        JsonObject snapshot = KeeperService.snapshot(server, "Native defaults verification", false);
        require(!snapshot.getAsJsonObject("spawnRates").has(OVERWORLD)
                        && !snapshot.getAsJsonObject("tierWeights").has(OVERWORLD),
                "Top-level settings must retain raw map omissions during explicit reload");
        JsonObject row = dimensionRow(snapshot, OVERWORLD);
        require(!row.get("hasRate").getAsBoolean() && row.get("rate").getAsInt() == 256
                        && row.get("nativeDefaultRate").getAsInt() == 256,
                "Overworld's missing raw rate must display its effective native default");
        for (int i = 0; i < 7; i++) {
            require(row.getAsJsonArray("nativeDefaultWeights").get(i).getAsDouble()
                            == KeeperValues.defaultsWeights().get(i),
                    "Snapshot did not expose the native default tier weights for reset/inheritance");
        }
    }

    private static JsonObject dimensionRow(JsonObject snapshot, String dimension) {
        for (JsonElement element : snapshot.getAsJsonArray("dimensions")) {
            JsonObject row = element.getAsJsonObject();
            if (row.get("id").getAsString().equals(dimension)) return row;
        }
        throw new AssertionError("Missing dimension in native fallback snapshot: " + dimension);
    }

    private static void verifyOrderOnlyEdit(MinecraftServer server, Path path, KeeperValues accepted) throws Exception {
        Map<String, List<Double>> reversed = new LinkedHashMap<>();
        reversed.put(ABSENT, ONLY_TWO);
        reversed.put(END, ONLY_FOUR);
        KeeperValues reordered = controls(accepted, reversed);
        require(accepted.equals(reordered) && !accepted.sameStoredControls(reordered),
                "The fixture must change only stored tier-entry order");
        KeeperValues effectiveBefore = KeeperService.values();
        Object nativeWeightsBefore = KeeperService.configuration().dimension_tier_weights;
        String externalText = Json5Patcher.patch(Files.readString(path, StandardCharsets.UTF_8), reordered);
        Files.writeString(path, externalText, StandardCharsets.UTF_8);
        String revisionAfterExternalEdit = KeeperService.snapshot(server, "External order edit", false)
                .get("revision").getAsString();
        boolean rejected = false;
        try { KeeperService.apply(server, accepted, revisionAfterExternalEdit); }
        catch (IllegalArgumentException expected) {
            rejected = expected.getMessage().contains("unapplied changes");
        }
        require(rejected, "An order-only external edit observed before snapshot must still require explicit reload");
        require(Files.readString(path, StandardCharsets.UTF_8).equals(externalText),
                "Rejected save overwrote the external order-only edit");
        require(accepted.sameStoredControls(KeeperService.storedValues())
                        && effectiveBefore.equals(KeeperService.values()),
                "Rejected save changed accepted raw controls or active native values");
        KeeperService.reload(server);
        require(reordered.sameStoredControls(KeeperService.storedValues()),
                "Explicit reload did not accept the raw order-only change");
        require(effectiveBefore.equals(KeeperService.values())
                        && nativeWeightsBefore == KeeperService.configuration().dimension_tier_weights,
                "An effectively unchanged edit replaced the native tier map unnecessarily");
        require(Files.readString(path, StandardCharsets.UTF_8).equals(externalText),
                "Explicit order-only reload changed native file bytes");
    }

    private static long verifyConcurrentRefresh() throws Exception {
        AtomicBoolean rebuilding = new AtomicBoolean(true);
        CountDownLatch readerReady = new CountDownLatch(1);
        CompletableFuture<Long> reader = CompletableFuture.supplyAsync(() -> {
            RandomSource random = RandomSource.create(219L);
            long count = 0;
            try {
                do {
                    require(RaidTier.getWeightedRandom(random, END) == RaidTier.TIER_FOUR,
                            "A concurrent native picker observed a cleared or partial tier cache");
                    count++;
                    if (count == 128) readerReady.countDown();
                } while (rebuilding.get() || count < 512);
                return count;
            } finally { readerReady.countDown(); }
        });
        try {
            require(readerReady.await(5, TimeUnit.SECONDS), "Concurrent native tier reader did not start");
            for (int i = 0; i < 256; i++) RaidTier.updateRandom();
        } finally { rebuilding.set(false); }
        return reader.get(10, TimeUnit.SECONDS);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
