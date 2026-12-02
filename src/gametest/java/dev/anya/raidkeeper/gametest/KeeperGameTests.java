package dev.anya.raidkeeper.gametest;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.necro.raid.dens.common.CobblemonRaidDens;
import com.necro.raid.dens.common.blocks.ModBlocks;
import com.necro.raid.dens.common.blocks.block.RaidCrystalBlock;
import com.necro.raid.dens.common.blocks.block.RaidHomeBlock;
import com.necro.raid.dens.common.blocks.entity.RaidCrystalBlockEntity;
import com.necro.raid.dens.common.data.raid.RaidBoss;
import com.necro.raid.dens.common.data.raid.RaidTier;
import com.necro.raid.dens.common.dimensions.ModDimensions;
import com.necro.raid.dens.common.raids.RaidSession;
import com.necro.raid.dens.common.raids.helpers.RaidHelper;
import com.necro.raid.dens.common.raids.helpers.RaidJoinHelper;
import com.necro.raid.dens.common.raids.helpers.RaidRegionHelper;
import com.necro.raid.dens.common.registry.CustomRaidRegistries;
import dev.anya.raidkeeper.config.KeeperValues;
import dev.anya.raidkeeper.config.Json5Patcher;
import dev.anya.raidkeeper.server.KeeperProtection;
import dev.anya.raidkeeper.server.KeeperService;
import dev.anya.raidkeeper.verification.PackagedRuntimeProbe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.QuartPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tschipp.carryon.common.carry.CarryOnData;
import tschipp.carryon.common.carry.CarryOnDataManager;
import tschipp.carryon.common.carry.PickupHandler;
import net.nicguzzo.wands.wand.Wand;
import net.nicguzzo.wands.wand.modes.CopyMode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Runs only in the separate hosted GameTest source set. Never package this class in
 * the production mod. All levels, fake players and config writes belong to the
 * disposable test run. A single test deliberately serializes global config edits.
 */
@GameTestHolder("raidkeeper_tests")
@PrefixGameTestTemplate(false)
public final class KeeperGameTests {
    private static final Logger LOG = LoggerFactory.getLogger("raidkeeper-tests");
    private static final List<Double> ONLY_TWO = List.of(0d, 1d, 0d, 0d, 0d, 0d, 0d);
    private static final List<Double> ONLY_FOUR = List.of(0d, 0d, 0d, 1d, 0d, 0d, 0d);
    private static final String OVERWORLD = "minecraft:overworld";
    private static final String END = "minecraft:the_end";
    private static final String ABSENT = "raidkeeper_tests:absent_dimension";
    private static final String NOISE_PROBE = "raidkeeper_tests:noise_probe";
    private static final int MAX_NATIVE_HOST_TICKS = 600;
    private static final Path RESULT = Path.of("raidkeeper-gametest-results.json");
    private static final Path MARKER = Path.of("raidkeeper-gametest-persistence.json");

    @GameTest(template = "empty", timeoutTicks = 3600, batch = "raidkeeper_serial")
    public static void existingRaidDensIntegration(GameTestHelper helper) {
        new Scenario(helper).start();
    }

    private static final class Scenario {
        private final GameTestHelper helper;
        private final MinecraftServer server;
        private final ServerLevel overworld;
        private final ServerLevel end;
        private final String phase = System.getProperty("raidkeeper.gametest.phase", "full");
        private final JsonArray evidence = new JsonArray();
        private final List<Fixture> fixtures = new ArrayList<>();
        private final List<DecorationJob> decorationJobs = new ArrayList<>();
        private KeeperValues original;
        private FakePlayer player;
        private RaidCrystalBlockEntity hostCrystal;
        private CompletableFuture<Optional<RaidBoss>> bossRequest;
        private ResourceLocation hostedBossId;
        private RaidSession session;
        private NativeRaidBattleFixture battleFixture;
        private BlockPos raidHome;
        private int polls;
        private int hostPolls;
        private boolean finished;
        private boolean leavePersistence;
        private int decorationJobIndex;
        private DecorationRun decoration;
        private final JsonArray dimensionModes = new JsonArray();
        private final Map<BlockPos, RaidCrystalBlockEntity> naturalControls = new LinkedHashMap<>();
        private final JsonObject dimensionBoundary = new JsonObject();

        private Scenario(GameTestHelper helper) {
            this.helper = helper;
            this.server = helper.getLevel().getServer();
            this.overworld = server.overworld();
            this.end = server.getLevel(Level.END);
        }

        private void start() {
            try {
                JsonObject runtimeIdentity = PackagedRuntimeProbe.capture(phase);
                pass("packaged_production_runtime", "Loaded production classes and module resources from "
                        + runtimeIdentity.getAsJsonObject("packaged_jar").get("filename").getAsString()
                        + "; SHA-256 " + runtimeIdentity.getAsJsonObject("packaged_jar").get("sha256").getAsString()
                        + ". Exact loaded upstream versions and deployed JVM verified; test code remains separate.");
                check(end != null, "Vanilla End must be available in the disposable server");
                original = KeeperService.storedValues();
                check(original != null, "Keeper must have loaded the existing native config");
                List<String> loadedLevels = new ArrayList<>();
                for (ServerLevel level : server.getAllLevels()) loadedLevels.add(level.dimension().location().toString());
                pass("world_fixture_bootstrap", "Actual minecraft:overworld generator: "
                        + overworld.getChunkSource().getGenerator().getClass().getName()
                        + "; loaded server dimensions: " + loadedLevels + ".");
                if (phase.equals("dimension-boundary")) {
                    check("true".equals(System.getenv("GITHUB_ACTIONS")) && "github-hosted".equals(System.getenv("RUNNER_ENVIRONMENT")), "This new scoped phase is hosted-only");
                    check("0a2ec9f7a4bf14d3b3d1490f2bdfe3850a13097bfa99e53d11ed5f35745813c1".equals(runtimeIdentity.getAsJsonObject("packaged_jar").get("sha256").getAsString()), "Dimension boundary requires the exact existing beta.3");
                    startDimensionBoundary();
                    return;
                }
                if (phase.equals("persist-read")) {
                    readPersistence();
                    complete();
                    return;
                }
                check(phase.equals("full") || phase.equals("persist-write"), "Unknown test phase: " + phase);
                player = new FakePlayer(overworld, new GameProfile(UUID.fromString("7a39665a-e6df-44f7-8442-b3c55f432004"), "KeeperTestPlayer"));
                player.setGameMode(GameType.SURVIVAL);
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_PICKAXE));
                check(!KeeperService.authorized(player), "An ordinary player must not be authorized to edit server settings");
                opFixture();
                try {
                    check(KeeperService.authorized(player), "The disposable OP player must be authorized to edit settings");
                } finally {
                    server.getPlayerList().deop(player.getGameProfile());
                }
                pass("permissions", "Ordinary player denied and a player with an explicit level-2 server op-list entry authorized by the production permission check. GameTestServer's default operator level is not used; packets are not simulated here.");
                generationAndWeights();
                configReloadAndRevision();
                protectionAndClaims();
                startChunkDecoration();
            } catch (Throwable failure) {
                fail(failure);
            }
        }

        private void generationAndWeights() throws Exception {
            set(true, true, Map.of(OVERWORLD, 1, END, 1, ABSENT, 7));
            check(server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(ABSENT))) == null,
                    "The absent optional-dimension fixture unexpectedly exists");
            check(KeeperService.values().spawnRates().get(ABSENT) == 7, "An absent optional dimension must remain a dormant config entry");
            pass("optional_dimension_absence", "A real absent dimension ID is retained safely; this is not an installed Aether or Eternal Starlight test.");

            var spawnable = TagKey.create(Registries.BIOME, ResourceLocation.parse("cobblemonraiddens:raid_spawnable"));
            check(overworld.getBiome(testPos(0)).is(spawnable), "Overworld fixture biome must be in the upstream spawnable tag");
            check(end.getBiome(endPos(0)).is(spawnable), "End fixture biome must be in the upstream spawnable tag");
            check(end.getBiome(endPos(0)).value().getGenerationSettings().features().stream()
                    .flatMap(set -> set.stream()).anyMatch(feature -> feature.is(ResourceKey.create(Registries.PLACED_FEATURE,
                            ResourceLocation.parse("cobblemonraiddens:raid_den_placed")))),
                    "End biome must reference the existing upstream placed feature");
            pass("upstream_biome_attachment", "End biome retains the upstream raid_den_placed feature; no second feature is registered by this test.");

            Fixture existing = configuredPlacement(overworld, testPos(0), true, "overworld_enabled");
            configuredPlacement(end, endPos(0), true, "end_enabled");
            BlockEntity existingEntity = overworld.getBlockEntity(existing.pos());
            set(false, true, Map.of(OVERWORLD, 1, END, 1));
            configuredPlacement(overworld, testPos(1), false, "global_off_overworld");
            configuredPlacement(end, endPos(1), false, "global_off_end");
            check(overworld.getBlockEntity(existing.pos()) == existingEntity, "Disabling generation must not replace or remove existing dens");
            set(true, true, Map.of(OVERWORLD, 1, END, 0));
            configuredPlacement(end, endPos(2), false, "end_zero_rate");
            set(true, true, Map.of(OVERWORLD, 1));
            configuredPlacement(end, endPos(3), false, "end_missing_rate");
            set(true, true, Map.of(OVERWORLD, 0, END, 1));
            configuredPlacement(overworld, testPos(2), false, "overworld_zero_rate");

            set(true, true, Map.of(OVERWORLD, 1, END, 1));
            RandomSource random = RandomSource.create(48732L);
            for (int i = 0; i < 128; i++) {
                check(RaidTier.getWeightedRandom(random, overworld) == RaidTier.TIER_TWO, "Overworld native picker ignored the applied tier weights");
                check(RaidTier.getWeightedRandom(random, end) == RaidTier.TIER_FOUR, "End native picker ignored the applied tier weights");
            }
            pass("per_dimension_tier_weights", "128 calls per real level to upstream RaidTier.getWeightedRandom selected only the configured nonzero tier.");
            pass("native_tier_cache_reload_and_fallback", NativeTierCacheFixture.verify(server, overworld, end));
        }

        private Fixture configuredPlacement(ServerLevel level, BlockPos pos, boolean expected, String name) {
            level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
            check(level.isEmptyBlock(pos), "Placement target must begin empty: " + pos);
            ConfiguredFeature<?, ?> feature = level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                    .get(ResourceLocation.parse("cobblemonraiddens:raid_den"));
            check(feature != null, "Missing real upstream configured feature");
            boolean result = feature.place(level, level.getChunkSource().getGenerator(), RandomSource.create(810L), pos);
            boolean crystal = level.getBlockState(pos).getBlock() instanceof RaidCrystalBlock;
            check(result == expected && crystal == expected, name + " produced an unexpected crystal/result");
            Fixture fixture = new Fixture(level, pos);
            if (crystal) {
                fixtures.add(fixture);
                // Preserve the placed identity while keeping unrelated asynchronous cycling out of these synchronous checks.
                level.setBlock(pos, level.getBlockState(pos).setValue(RaidCrystalBlock.ACTIVE, false)
                        .setValue(RaidCrystalBlock.CAN_RESET, false), 2);
            }
            pass(name, "Direct invocation of the registered upstream ConfiguredFeature on a real server level: placed=" + result
                    + ". This is not a fresh-chunk decoration test.");
            return fixture;
        }

        private void configReloadAndRevision() throws IOException {
            KeeperValues before = KeeperService.values();
            String beforeRevision = KeeperService.revision();
            KeeperService.reload(server);
            check(before.equals(KeeperService.values()), "Reload must preserve saved current settings");
            String current = KeeperService.revision();
            try {
                KeeperService.apply(server, before, "stale-" + beforeRevision);
                throw new AssertionError("A stale settings revision was accepted");
            } catch (IllegalArgumentException expected) {
                check(before.equals(KeeperService.values()), "Rejected stale edit changed effective settings");
                check(current.equals(KeeperService.revision()), "Rejected stale edit changed revision");
            }
            Path nativeFile = FMLPaths.CONFIGDIR.get().resolve("cobblemonraiddens/common.json5");
            byte[] valid = Files.readAllBytes(nativeFile);
            try {
                Files.writeString(nativeFile, "{ enable_spawning: [", StandardCharsets.UTF_8);
                boolean rejected = false;
                try { KeeperService.reload(server); }
                catch (IOException | IllegalArgumentException expected) { rejected = true; }
                check(rejected, "Malformed config must be rejected explicitly");
                check(before.equals(KeeperService.values()), "Malformed reload replaced the last known good settings");
            } finally {
                Files.write(nativeFile, valid);
                KeeperService.reload(server);
            }
            pass("reload_and_stale_revision", "Saved settings survived production reload; malformed native JSON5 and stale edits were rejected without replacing effective values.");

            String originalText = Files.readString(nativeFile, StandardCharsets.UTF_8);
            KeeperValues external = new KeeperValues(before.enableSpawning(), before.canBreak(),
                    Map.of(OVERWORLD, 37, END, 0), before.tierWeights());
            String editedText = Json5Patcher.patch(originalText, external);
            try {
                Files.writeString(nativeFile, editedText, StandardCharsets.UTF_8);
                // Open the snapshot after the external write: a fresh revision alone must not bless a
                // file whose controlled settings have not yet been explicitly loaded into the server.
                JsonObject snapshot = KeeperService.snapshot(server, "External edit conflict probe", false);
                boolean rejected = false;
                try { KeeperService.apply(server, before, snapshot.get("revision").getAsString()); }
                catch (IOException | IllegalArgumentException expected) { rejected = true; }
                check(rejected, "A valid external controlled edit was silently overwritten by a newly opened snapshot");
                check(Files.readString(nativeFile, StandardCharsets.UTF_8).equals(editedText),
                        "Rejected save changed the externally edited file bytes");
                check(before.equals(KeeperService.values()), "Rejected save changed the still-active settings");
                KeeperService.reload(server);
                check(external.equals(KeeperService.values()), "Explicit reload did not adopt the valid external edit");
                check(Files.readString(nativeFile, StandardCharsets.UTF_8).equals(editedText),
                        "Explicit reload rewrote the externally edited file");
            } finally {
                Files.writeString(nativeFile, originalText, StandardCharsets.UTF_8);
                KeeperService.reload(server);
            }
            pass("external_controlled_edit_conflict", "A valid native file edit made before opening a new snapshot was preserved byte-for-byte when save was rejected; only explicit reload adopted it.");
        }

        private void startChunkDecoration() throws IOException {
            ServerLevel probe = server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(NOISE_PROBE)));
            check(probe != null, "The test-only Overworld-noise dimension was not loaded");
            check(probe.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator,
                    "The test probe must use the actual vanilla noise generator");
            check(end.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator,
                    "The real End must retain its native noise generator");
            addDecorationJobs(probe, "Vanilla Overworld noise and biomes in the test-only noise_probe dimension; not minecraft:overworld.");
            addDecorationJobs(end, "The actual minecraft:the_end dimension and its native noise generator.");
            addOptionalDecorationJobs("aether:the_aether");
            addOptionalDecorationJobs("eternal_starlight:starlight");
            nextDecorationJob();
        }

        private void startDimensionBoundary() throws IOException {
            ServerLevel probe = server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(NOISE_PROBE)));
            check(probe != null && probe.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator,
                    "The already-supported test-only noise dimension must retain its native vanilla generator");
            check(!ModList.get().isLoaded("aether") && !ModList.get().isLoaded("eternal_starlight"), "No new optional-world input is scoped");
            check(KeeperService.compatibleBiomes(probe) > 0, "Existing upstream feature attachment is absent");
            dimensionBoundary.addProperty("dimension", NOISE_PROBE);
            dimensionBoundary.addProperty("world_seed", probe.getSeed());
            dimensionBoundary.addProperty("generator", probe.getChunkSource().getGenerator().getClass().getName());
            dimensionBoundary.addProperty("policy_source", "Explicit synthetic disposable settings; no private or archived preset imported");
            dimensionBoundary.addProperty("global_generation_enabled_in_both_modes", true);
            dimensionBoundary.addProperty("direct_feature_invocations", 0);
            dimensionBoundary.addProperty("rendered_client", false);
            dimensionBoundary.add("initial_stored_controls", original.toJson());
            decorationJobs.add(new DecorationJob(probe, true, 1, 64, "enabled", "Positive control in the already-supported synthetic noise_probe dimension, using native Overworld noise/biomes; not minecraft:overworld or an optional dimension."));
            decorationJobs.add(new DecorationJob(probe, true, 0, 16, "excluded", "Same namespaced dimension with only its per-dimension rate changed from 1 to 0; global generation remains enabled."));
            nextDecorationJob();
        }

        private void setDimensionBoundaryPolicy(DecorationJob job) throws IOException {
            Map<String,Integer> rates = new LinkedHashMap<>(original.spawnRates());
            rates.put(NOISE_PROBE,job.rate());
            KeeperValues policy = new KeeperValues(true,original.canBreak(),rates,original.tierWeights());
            KeeperService.apply(server,policy,KeeperService.revision());
            check(KeeperService.storedValues().equals(policy) && KeeperService.values().enableSpawning()
                    && KeeperService.values().spawnRates().get(NOISE_PROBE) == job.rate(), "Packaged apply did not publish the scoped native dimension policy");
            check(KeeperService.storedValues().tierWeights().equals(original.tierWeights())
                    && KeeperService.storedValues().canBreak() == original.canBreak(), "Unrelated synthetic controls changed");
            if (job.rate() == 0) assertNaturalControlsRetained(job.level());
        }

        private void assertNaturalControlsRetained(ServerLevel level) {
            check(!naturalControls.isEmpty(), "Denial requires an actual naturally placed positive control first");
            naturalControls.forEach((pos,entity) -> check(level.getBlockState(pos).getBlock() instanceof RaidCrystalBlock
                    && level.getBlockEntity(pos) == entity, "A per-dimension future-generation edit changed an existing natural den"));
        }

        private void recordDimensionMode(DecorationJob job) {
            JsonObject observed = DimensionGenerationObservation.finish();
            int entries = observed.get("entries").getAsInt();
            check(entries > 0 && observed.get("returns").getAsInt() == entries
                    && observed.get("eligible_before_dimension_gate").getAsInt() == entries,
                    "No complete native worldgen feature attempts past all pre-dimension prerequisites");
            for (var value : observed.getAsJsonArray("attempts"))
                check(value.getAsJsonObject().get("dimension_rate").getAsInt() == job.rate(), "Native feature observed an unexpected dimension rate");
            if (job.rate() == 1) {
                check(observed.get("random_gate_entries").getAsInt() == entries && observed.get("native_successes").getAsInt() > 0
                        && decoration.crystals > 0, "Positive control did not place a den through native random/terrain gates");
            } else {
                check(observed.get("random_gate_entries").getAsInt() == 0 && observed.get("native_successes").getAsInt() == 0
                        && decoration.crystals == 0, "Rate-zero denial did not return before random sampling");
                assertNaturalControlsRetained(job.level());
            }
            observed.addProperty("global_generation_enabled",true); observed.addProperty("dimension_rate",job.rate());
            observed.addProperty("requested_full_chunks",decoration.chunks); observed.addProperty("observed_crystal_block_entities",decoration.crystals);
            observed.addProperty("freshness", "Previously absent region file and unloaded generation footprint, rechecked after read-only native terrain admission");
            observed.addProperty("existing_positive_controls_retained",job.rate() == 0);
            dimensionModes.add(observed);
            pass("native_dimension_gate_"+job.mode(), "Native biome-decoration calls="+entries+", random-gate entries="
                    +observed.get("random_gate_entries")+", native successes="+observed.get("native_successes")
                    +", actual crystals in requested FULL chunks="+decoration.crystals+". No test placement or RNG override.");
        }

        private void addOptionalDecorationJobs(String dimension) {
            ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(dimension)));
            if (level == null) {
                check(!Boolean.getBoolean("raidkeeper.gametest.requireOptionalDimensions"),
                        "The optional-world hosted run requires the actual dimension " + dimension);
                check(!ModList.get().isLoaded(ResourceLocation.parse(dimension).getNamespace()),
                        "The optional mod is installed but its expected real dimension is missing: " + dimension);
                record("optional_world_" + dimension, "skipped", "The actual optional dimension is absent; its generator was not tested.");
            } else {
                addDecorationJobs(level, "The actual installed optional dimension " + dimension + " and its existing generator.");
            }
        }

        private void addDecorationJobs(ServerLevel level, String scope) {
            check(KeeperService.compatibleBiomes(level) > 0,
                    "No native Raid Dens feature is attached to the fixture dimension's possible biomes: " + level.dimension().location());
            decorationJobs.add(new DecorationJob(level, true, 1, 64, "enabled", scope));
            decorationJobs.add(new DecorationJob(level, true, 0, 16, "excluded", scope));
            decorationJobs.add(new DecorationJob(level, false, 1, 16, "global_off", scope));
        }

        private void nextDecorationJob() throws IOException {
            if (decorationJobIndex == decorationJobs.size()) {
                if (phase.equals("dimension-boundary")) {
                    dimensionBoundary.addProperty("completed", dimensionModes.size() == 2 && !naturalControls.isEmpty());
                    dimensionBoundary.addProperty("existing_positive_controls_retained",naturalControls.size());
                    JsonArray controls = new JsonArray();
                    naturalControls.forEach((pos,entity) -> { JsonObject c = new JsonObject(); c.addProperty("x",pos.getX()); c.addProperty("y",pos.getY()); c.addProperty("z",pos.getZ()); c.addProperty("den_uuid",entity.getUuid().toString()); controls.add(c); });
                    dimensionBoundary.add("positive_controls",controls);
                    pass("dimension_boundary_positive_control", "Exactly one synthetic namespaced allow/deny boundary: real native natural placement at rate 1, nonzero native attempts rejected before RNG at rate 0, global generation enabled throughout and existing den block entities retained.");
                    complete();
                    return;
                }
                startRaid();
                return;
            }
            DecorationJob job = decorationJobs.get(decorationJobIndex);
            if (phase.equals("dimension-boundary")) setDimensionBoundaryPolicy(job);
            else set(job.spawning(), true, Map.of(job.level().dimension().location().toString(), job.rate()));
            // Freshness is established from storage and loaded chunks, not by choosing extreme coordinates.
            int base = findFreshRegion(job, 1024 + 256 * decorationJobIndex);
            decoration = new DecorationRun(job, base + 8, base + 8);
            if (phase.equals("dimension-boundary")) DimensionGenerationObservation.begin(job.mode(),job.level(),base+8,base+8,job.limit());
            decorationJobIndex++;
            helper.runAfterDelay(1, this::generateNextChunk);
        }

        /** Require an absent region file plus unloaded chunks before requesting any generation. */
        private int findFreshRegion(DecorationJob job, int candidate) {
            ServerLevel level = job.level();
            Path world = server.getWorldPath(LevelResource.ROOT);
            ResourceLocation dimension = level.dimension().location();
            Path folder;
            if (level.dimension().equals(Level.OVERWORLD)) folder = world;
            else if (level.dimension().equals(Level.NETHER)) folder = world.resolve("DIM-1");
            else if (level.dimension().equals(Level.END)) folder = world.resolve("DIM1");
            else folder = world.resolve("dimensions").resolve(dimension.getNamespace()).resolve(dimension.getPath());
            int rejectedTerrain = 0;
            String lastTerrain = "No fresh candidate was available";
            for (int attempt = 0; attempt < 32; attempt++, candidate += 128) {
                Path region = folder.resolve("region").resolve("r." + (candidate >> 5) + "." + (candidate >> 5) + ".mca");
                if (Files.exists(region)) continue;
                if (!unloadedFootprint(level, candidate)) continue;
                TerrainProbe terrain = sampleNativeTerrain(job, candidate + 8);
                lastTerrain = terrain.describe();
                check(!Files.exists(region) && unloadedFootprint(level, candidate),
                        "Native base-terrain inspection unexpectedly loaded or saved real chunks for " + dimension);
                if (terrain.suitable()) {
                    pass("terrain_admission_" + dimension + "_" + job.mode(),
                            "Existing generator base columns and biome source inspected before FULL chunk requests; "
                                    + "first chunk=" + (candidate + 8) + "," + (candidate + 8)
                                    + ", rejected fresh terrain candidates=" + rejectedTerrain + "; " + lastTerrain
                                    + ". Admission only: actual native decoration is verified separately.");
                    return candidate;
                }
                rejectedTerrain++;
                LOG.info("RAIDKEEPER_TERRAIN_REJECT {} {} firstChunk={},{} {}", dimension, job.mode(),
                        candidate + 8, candidate + 8, lastTerrain);
            }
            throw new GameTestAssertException("Could not find a previously absent region with sampled native ground and "
                    + "Raid Dens biome attachment for " + dimension + " after 32 candidates; " + lastTerrain);
        }

        private boolean unloadedFootprint(ServerLevel level, int candidate) {
            // The 8x8 target and its neighboring generation dependency halo lie inside this region.
            for (int x = candidate; x < candidate + 24; x++) {
                for (int z = candidate; z < candidate + 24; z++) {
                    if (level.getChunkSource().getChunkNow(x, z) != null) return false;
                }
            }
            return true;
        }

        private TerrainProbe sampleNativeTerrain(DecorationJob job, int firstChunk) {
            ServerLevel level = job.level();
            NativeBaseColumns columns = new NativeBaseColumns(level);
            TerrainProbe result = new TerrainProbe();
            var featureKey = ResourceKey.create(Registries.PLACED_FEATURE,
                    ResourceLocation.parse("cobblemonraiddens:raid_den_placed"));
            var spawnable = TagKey.create(Registries.BIOME, ResourceLocation.parse("cobblemonraiddens:raid_spawnable"));
            int rows = (job.limit() + 7) / 8;
            for (int row = 0; row < rows; row += Math.max(1, rows / 4)) {
                for (int column = 0; column < 8; column += 2) {
                    int x = (firstChunk + column) * 16 + 8;
                    int z = (firstChunk + row) * 16 + 8;
                    int reportedHeight = columns.generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG,
                            level, columns.random);
                    // Some real mod generators report the last ground Y from getBaseHeight rather
                    // than vanilla's first-air Y. Derive the surface from their actual native column.
                    int height = columns.firstAirAboveSurface(x, z);
                    var biome = columns.generator.getBiomeSource().getNoiseBiome(QuartPos.fromBlock(x),
                            QuartPos.fromBlock(Math.max(height, level.getMinBuildHeight() + 1)), QuartPos.fromBlock(z),
                            columns.random.sampler());
                    boolean attached = biome.value().getGenerationSettings().features().stream()
                            .flatMap(set -> set.stream()).anyMatch(feature -> feature.is(featureKey));
                    String biomeId = biome.unwrapKey().map(key -> key.location().toString()).orElse("<unkeyed>");
                    result.biomes.add(biomeId + ":attached=" + attached);
                    result.samples++;
                    boolean voidColumn = height <= level.getMinBuildHeight() || height >= level.getMaxBuildHeight();
                    BlockPos target = new BlockPos(x, height, z);
                    BlockState ground = columns.getBlockState(target.below());
                    BlockState above = columns.getBlockState(target);
                    boolean fluid = !ground.getFluidState().isEmpty();
                    boolean clear = above.isAir();
                    boolean sturdy = !ground.isAir() && ground.isFaceSturdy(columns, target.below(), Direction.UP);
                    boolean compatible = attached && biome.is(spawnable);
                    boolean viable = !voidColumn && !fluid && clear && sturdy && compatible;
                    if (voidColumn) result.voidColumns++;
                    if (fluid) result.fluidColumns++;
                    if (!clear) result.headroomRejected++;
                    if (!sturdy) result.supportRejected++;
                    if (!compatible) result.biomeRejected++;
                    String detail = "(" + x + "," + height + "," + z + ") biome=" + biomeId
                            + " ground=" + BuiltInRegistries.BLOCK.getKey(ground.getBlock())
                            + " reportedBaseHeight=" + reportedHeight + " airAbove=" + clear
                            + " sturdy=" + sturdy + " attached=" + attached;
                    if (viable) {
                        result.viable++;
                        result.rows.add(row);
                        result.columns.add(column);
                        if (result.validExamples.size() < 4) result.validExamples.add(detail);
                    } else if (result.invalidExamples.size() < 2) result.invalidExamples.add(detail);
                }
            }
            return result;
        }

        private void generateNextChunk() {
            if (finished) return;
            try {
                DecorationJob job = decoration.job;
                int x = decoration.baseX + decoration.chunks % 8;
                int z = decoration.baseZ + decoration.chunks / 8;
                // This requests a real FULL chunk through ServerChunkCache/ChunkMap. There is no
                // call to Feature.place or PlacedFeature.place in this generation verification.
                var chunk = job.level().getChunk(x, z);
                for (BlockPos pos : chunk.getBlockEntitiesPos()) {
                    if (chunk.getBlockState(pos).getBlock() instanceof RaidCrystalBlock) {
                        check(chunk.getBlockEntity(pos) instanceof RaidCrystalBlockEntity,
                                "A naturally generated crystal did not have its native block entity");
                        decoration.crystals++;
                        if (phase.equals("dimension-boundary") && job.rate() == 1)
                            naturalControls.put(pos.immutable(),(RaidCrystalBlockEntity)chunk.getBlockEntity(pos));
                    }
                }
                decoration.chunks++;
                boolean enabled = job.spawning() && job.rate() > 0;
                if (!enabled) check(decoration.crystals == 0, "Natural dens generated in a fresh " + job.mode()
                        + " zone for " + job.level().dimension().location());
                if ((enabled && decoration.crystals > 0) || decoration.chunks == job.limit()) {
                    check(!enabled || decoration.crystals > 0, "No native den generated within " + job.limit()
                            + " fresh chunks with rate 1 in " + job.level().dimension().location());
                    pass("fresh_chunks_" + job.level().dimension().location() + "_" + job.mode(),
                            job.scope() + " Previously absent region; requested FULL chunks=" + decoration.chunks
                                    + ", actual native crystal block entities=" + decoration.crystals
                                    + ", spawning=" + job.spawning() + ", rate=" + job.rate()
                                    + ", first chunk=" + decoration.baseX + "," + decoration.baseZ
                                    + ". Includes natural biome decoration and upstream placement modifiers.");
                    if (phase.equals("dimension-boundary")) recordDimensionMode(job);
                    decoration = null;
                    nextDecorationJob();
                } else {
                    helper.runAfterDelay(1, this::generateNextChunk);
                }
            } catch (Throwable failure) {
                fail(failure);
            }
        }

        private void protectionAndClaims() throws IOException, ReflectiveOperationException, CommandSyntaxException {
            set(true, false, Map.of(OVERWORLD, 1, END, 1));
            Fixture locked = crystal(testPos(6), false);
            BlockEntity beforeEntity = overworld.getBlockEntity(locked.pos());
            check(KeeperProtection.isProtected(overworld, locked.pos(), overworld.getBlockState(locked.pos())), "Unbreakable setting did not protect the crystal");
            check(!player.gameMode.destroyBlock(locked.pos()), "ServerPlayerGameMode accepted protected crystal breaking");
            check(overworld.getBlockEntity(locked.pos()) == beforeEntity, "Failed break altered the crystal block entity");
            opFixture();
            player.setGameMode(GameType.CREATIVE);
            try {
                check(!player.gameMode.destroyBlock(locked.pos()), "A creative operator bypassed protected crystal breaking");
            } finally {
                player.setGameMode(GameType.SURVIVAL);
                server.getPlayerList().deop(player.getGameProfile());
            }
            AABB dropArea = new AABB(locked.pos()).inflate(2);
            int dropsBefore = overworld.getEntitiesOfClass(ItemEntity.class, dropArea).stream()
                    .mapToInt(item -> item.getItem().getCount()).sum();
            check(!overworld.destroyBlock(locked.pos(), true, player, 512),
                    "The direct world destruction path accepted a protected crystal");
            int dropsAfter = overworld.getEntitiesOfClass(ItemEntity.class, dropArea).stream()
                    .mapToInt(item -> item.getItem().getCount()).sum();
            check(dropsAfter == dropsBefore, "Rejected world destruction emitted duplicate crystal drops");
            overworld.removeBlockEntity(locked.pos());
            check(overworld.getBlockEntity(locked.pos()) == beforeEntity, "Carry-style preliminary block entity removal bypassed protection");
            overworld.removeBlock(locked.pos(), false);
            check(overworld.getBlockState(locked.pos()).getBlock() instanceof RaidCrystalBlock, "Carry-style removeBlock bypassed protection");
            overworld.getChunkAt(locked.pos()).setBlockState(locked.pos(), Blocks.AIR.defaultBlockState(), false);
            check(overworld.getBlockState(locked.pos()).getBlock() instanceof RaidCrystalBlock, "Direct LevelChunk replacement bypassed protection");
            pass("protected_break_and_relocation", "Actual player destruction (including creative operator), Level.destroyBlock with drops, Level.removeBlockEntity, Level.removeBlock and LevelChunk.setBlockState preserved the same crystal entity without duplicate drops. This is a removal-path fixture, not a Carry On UI test.");
            carryOnPickup(locked);
            buildingWandsDrops();
            buildingWandsCopyAndPlacement();
            cloneCommands();

            set(true, true, Map.of(OVERWORLD, 1, END, 1));
            check(!KeeperProtection.isProtected(overworld, locked.pos(), overworld.getBlockState(locked.pos())), "Idle ordinary crystal did not become breakable");
            check(player.gameMode.destroyBlock(locked.pos()), "Normal server destruction path failed for an allowed idle crystal");
            check(overworld.isEmptyBlock(locked.pos()), "Allowed idle crystal remained after destruction");
            pass("ordinary_break", "The server destruction path removed an idle ordinary crystal with a netherite pickaxe; mining duration is not measured.");

            Fixture claimed = crystal(testPos(7), false);
            ClaimDenyFixture claim = new ClaimDenyFixture(overworld, claimed.pos());
            NeoForge.EVENT_BUS.register(claim);
            try {
                check(!player.gameMode.destroyBlock(claimed.pos()), "A separately cancelled claim break was allowed");
                check(claim.seen > 0, "The claim-cancellation fixture did not receive the actual break event");
                check(overworld.getBlockState(claimed.pos()).getBlock() instanceof RaidCrystalBlock, "Claim-denied crystal was removed");
            } finally {
                NeoForge.EVENT_BUS.unregister(claim);
            }
            pass("claim_cancellation_preserved", "A separate highest-priority BreakEvent listener denied a real destroyBlock attempt and the addon preserved that cancellation. This is an event-contract fixture, not a claim-mod installation.");

            if (ModList.get().isLoaded("openpartiesandclaims")) {
                pass("actual_opac_claim_protection", OpacClaimsFixture.verify(overworld, player, claimed.pos()));
            } else {
                record("actual_opac_claim_protection", "skipped", "Open Parties and Claims 0.33.0 is absent from this job; only the separate generic claim-event cancellation contract was checked here.");
            }

            Fixture adventure = crystal(testPos(8), true);
            check(KeeperProtection.isProtected(overworld, adventure.pos(), overworld.getBlockState(adventure.pos())), "Adventure crystal was not protected while can_break=true");
            check(!player.gameMode.destroyBlock(adventure.pos()), "Adventure crystal broke while ordinary crystals were enabled");
            check(overworld.getBlockState(adventure.pos()).getBlock() instanceof RaidCrystalBlock, "Adventure crystal disappeared");
            pass("adventure_protection", "Actual server destruction was rejected for an adventure-marked crystal while ordinary breaking was enabled.");
        }

        private void carryOnPickup(Fixture protectedCrystal) throws IOException {
            check(ModList.get().isLoaded("carryon"), "The exact pinned Carry On dependency must be loaded for this integration test");
            KeeperValues previous = KeeperService.values();
            CarryOnData previousCarry = CarryOnDataManager.getCarryData(player).clone();
            ItemStack mainHand = player.getMainHandItem().copy();
            ItemStack offHand = player.getOffhandItem().copy();
            Vec3 previousPosition = player.position();
            BlockPos chest = testPos(9);
            BlockEntity originalEntity = overworld.getBlockEntity(protectedCrystal.pos());
            AABB drops = new AABB(protectedCrystal.pos()).inflate(2);
            int originalDrops = overworld.getEntitiesOfClass(ItemEntity.class, drops).stream()
                    .mapToInt(item -> item.getItem().getCount()).sum();
            try {
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                player.setPos(Vec3.atCenterOf(protectedCrystal.pos()).add(0, 0, 1));
                prepareCarryData();
                check(PickupHandler.canCarryGeneral(player), "The Carry On fixture does not satisfy its ordinary hand/key/tick conditions");
                CarryPickupObservation.begin(player, protectedCrystal.pos());
                check(!PickupHandler.tryPickUpBlock(player, protectedCrystal.pos(), overworld, null),
                        "Carry On accepted a protected crystal pickup");
                check(CarryPickupObservation.entries() == 0,
                        "Protected pickup reached Carry On's original body instead of Keeper's HEAD guard returning first");
                check(!CarryOnDataManager.getCarryData(player).isCarrying(), "Rejected pickup created a carried clone");
                check(overworld.getBlockEntity(protectedCrystal.pos()) == originalEntity,
                        "Rejected Carry On pickup replaced or removed the source entity");
                check(overworld.getEntitiesOfClass(ItemEntity.class, drops).stream().mapToInt(item -> item.getItem().getCount()).sum() == originalDrops,
                        "Rejected Carry On pickup created dropped items");

                set(true, true, Map.of(OVERWORLD, 1, END, 1));
                check(!KeeperProtection.isProtected(overworld, protectedCrystal.pos(), overworld.getBlockState(protectedCrystal.pos())),
                        "The unprotected Carry On control is still protected by Keeper");
                prepareCarryData();
                CarryPickupObservation.begin(player, protectedCrystal.pos());
                check(!PickupHandler.tryPickUpBlock(player, protectedCrystal.pos(), overworld, null),
                        "The native relocation exclusion unexpectedly allowed the crystal");
                check(CarryPickupObservation.entries() == 1,
                        "The unprotected crystal did not reach the same instrumented original Carry On body");
                check(!CarryOnDataManager.getCarryData(player).isCarrying() && overworld.getBlockEntity(protectedCrystal.pos()) == originalEntity,
                        "The native exclusion control altered carried data or the source crystal");

                overworld.setBlock(chest.below(), Blocks.STONE.defaultBlockState(), 3);
                check(overworld.isEmptyBlock(chest), "The ordinary Carry On control target must start empty");
                check(overworld.setBlock(chest, Blocks.CHEST.defaultBlockState(), 3), "Could not place the ordinary chest control");
                player.setPos(Vec3.atCenterOf(chest).add(0, 0, 1));
                prepareCarryData();
                CarryPickupObservation.begin(player, chest);
                check(PickupHandler.tryPickUpBlock(player, chest, overworld, null),
                        "Carry On's ordinary chest pickup control failed");
                check(CarryPickupObservation.entries() == 1, "The successful ordinary pickup did not reach the observation point");
                CarryOnData pickedUp = CarryOnDataManager.getCarryData(player);
                check(pickedUp.isCarrying() && pickedUp.getBlock().is(Blocks.CHEST) && overworld.isEmptyBlock(chest),
                        "Ordinary Carry On pickup failed to carry one chest and remove its source");
                pass("actual_carry_on_head_guard", "Invoked the real pinned PickupHandler with valid empty-hand/key/tick conditions. Protected crystal returned before an observation point at the first original instruction, with no carried clone, source change or extra drops. The same unprotected crystal reached the original body and respected its native exclusion; a chest control was actually picked up. This is server-handler verification, not a client keybind/UI test.");
            } finally {
                CarryPickupObservation.end();
                CarryOnDataManager.setCarryData(player, previousCarry);
                player.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
                player.setItemInHand(InteractionHand.MAIN_HAND, mainHand);
                player.setItemInHand(InteractionHand.OFF_HAND, offHand);
                player.setPos(previousPosition);
                overworld.removeBlock(chest, false);
                KeeperService.apply(server, previous, KeeperService.revision());
            }
        }

        private void prepareCarryData() {
            CarryOnData data = new CarryOnData(new CompoundTag());
            data.setKeyPressed(true);
            CarryOnDataManager.setCarryData(player, data);
            // The setter records the current tick; model a key press from the preceding tick.
            CarryOnDataManager.getCarryData(player).setTick(player.tickCount - 1);
        }

        private void buildingWandsDrops() throws IOException, ReflectiveOperationException {
            check(ModList.get().isLoaded("wands"), "The pinned Building Wands dependency must be loaded");
            KeeperValues previous = KeeperService.values();
            ItemStack savedOffhand = player.getOffhandItem().copy();
            try {
                for (int route = 0; route < 2; route++) {
                    boolean container = route == 1;
                    set(true, false, Map.of(OVERWORLD, 1, END, 1));
                    Fixture target = crystal(testPos(11 + route), false);
                    DenSnapshot original = snapshotDen(target);
                    player.setItemInHand(InteractionHand.OFF_HAND, container ? new ItemStack(Items.SHULKER_BOX) : ItemStack.EMPTY);
                    Wand wand = new Wand();
                    wand.level = overworld;
                    wand.player = player;
                    wand.pos = target.pos();
                    wand.creative = false;
                    wand.mine_to_inventory = container;
                    wand.drop_on_player = false;
                    // This is the exact 2.14 handler's ordinary tool context, which is package-private.
                    // No validation or protection method is replaced by the fixture.
                    var digger = Wand.class.getDeclaredField("digger_item");
                    digger.setAccessible(true);
                    digger.set(wand, new ItemStack(Items.NETHERITE_PICKAXE));
                    int dropsBefore = denDrops(target.pos());
                    int containedBefore = carriedContainerDens();
                    WandDestroyObservation.begin(wand, target.pos());
                    check(!wand.destroyBlock(target.pos(), true), "Building Wands destroyed a protected crystal");
                    check(WandDestroyObservation.entries() == 0,
                            "Protected Wand destruction reached the original pre-drop body after Keeper should have denied it");
                    assertDenUnchanged(original, "Denied Wand destruction");
                    check(denDrops(target.pos()) == dropsBefore && carriedContainerDens() == containedBefore,
                            "Denied Wand destruction awarded duplicated world or container items");

                    set(true, true, Map.of(OVERWORLD, 1, END, 1));
                    WandDestroyObservation.begin(wand, target.pos());
                    check(wand.destroyBlock(target.pos(), true), "The same unprotected Wand control did not remove its ordinary crystal");
                    check(WandDestroyObservation.entries() == 1, "The ordinary Wand control did not reach its native pre-drop body");
                    check(overworld.isEmptyBlock(target.pos()), "The allowed Wand control left its source block in place");
                    check(denDrops(target.pos()) - dropsBefore == (container ? 0 : 1)
                                    && carriedContainerDens() - containedBefore == (container ? 1 : 0),
                            "The allowed Wand control did not produce exactly one crystal through its selected award route");
                    pass(container ? "actual_building_wands_container_guard" : "actual_building_wands_world_drop_guard",
                            "Real Building Wands 2.14 destroyBlock handler: protected nonnatural crystal returned before the observed native pre-drop body with no source/NBT loss and no awarded items. The identical unprotected control removed the source and awarded exactly one crystal to "
                                    + (container ? "the real offhand shulker container." : "the world."));
                }
            } finally {
                WandDestroyObservation.end();
                player.setItemInHand(InteractionHand.OFF_HAND, savedOffhand);
                KeeperService.apply(server, previous, KeeperService.revision());
            }
        }

        private int denDrops(BlockPos pos) {
            return overworld.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2)).stream()
                    .filter(entity -> entity.getItem().is(ModBlocks.RAID_CRYSTAL_BLOCK.value().asItem()))
                    .mapToInt(entity -> entity.getItem().getCount()).sum();
        }

        private int carriedContainerDens() {
            return player.getOffhandItem().getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY).stream()
                    .filter(stack -> stack.is(ModBlocks.RAID_CRYSTAL_BLOCK.value().asItem())).mapToInt(ItemStack::getCount).sum();
        }

        private void buildingWandsCopyAndPlacement() throws IOException, ReflectiveOperationException {
            KeeperValues previous = KeeperService.values();
            try {
                set(true, false, Map.of(OVERWORLD, 1, END, 1));
                // Keep auxiliary fixtures above the small template and its visible test frame.
                // Prepare only these named ordinary cells, never an existing den or block entity.
                BlockPos stone = helper.absolutePos(new BlockPos(2, 12, 4));
                prepareOrdinaryFixture(stone, stone.east(), stone.offset(4, 0, 0), stone.offset(8, 0, 0));
                overworld.setBlock(stone, Blocks.STONE.defaultBlockState(), 3);
                Fixture source = crystal(stone.east(), false);
                ((RaidCrystalBlockEntity) overworld.getBlockEntity(source.pos())).setClears(7);
                DenSnapshot originalSource = snapshotDen(source);
                Wand wand = new Wand();
                wand.level = overworld;
                wand.player = player;
                wand.pos = stone;
                wand.preview = false;
                wand.setP1(stone);
                wand.setP2(source.pos());
                CopyMode copy = new CopyMode();
                copy.place_in_buffer(wand);
                check(wand.copy_paste_buffer.size() == 1 && wand.copy_paste_buffer.firstElement().state.is(Blocks.STONE),
                        "Building Wands copied a protected crystal or lost an ordinary selected block");
                assertDenUnchanged(originalSource, "Building Wands protected-source copy");
                set(true, true, Map.of(OVERWORLD, 1, END, 1));
                copy.place_in_buffer(wand);
                check(wand.copy_paste_buffer.size() == 2 && wand.copy_paste_buffer.stream()
                                .anyMatch(entry -> entry.state.getBlock() instanceof RaidCrystalBlock),
                        "The ordinary same-source Wands copy control did not retain its native behavior");
                pass("actual_building_wands_copy_guard", "The real CopyMode buffer retained selected stone, omitted the protected crystal, and preserved its original NBT; after enabling ordinary breaking the same source selection copied both native states.");

                set(true, false, Map.of(OVERWORLD, 1, END, 1));
                Fixture destination = crystal(stone.offset(4, 0, 0), false);
                ((RaidCrystalBlockEntity) overworld.getBlockEntity(destination.pos())).setClears(19);
                DenSnapshot originalDestination = snapshotDen(destination);
                wand.creative = true;
                wand.destroy = false;
                wand.use = false;
                wand.wand_stack = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("wands:diamond_wand")));
                check(!wand.wand_stack.isEmpty(), "The real diamond wand item is missing");
                var placement = Wand.class.getDeclaredMethod("place_block", BlockPos.class, BlockState.class);
                placement.setAccessible(true);
                BlockState changedCrystal = originalDestination.state().setValue(RaidCrystalBlock.ACTIVE, true)
                        .setValue(RaidCrystalBlock.CAN_RESET, true);
                check(!(Boolean) placement.invoke(wand, destination.pos(), changedCrystal),
                        "Wands accepted a same-block state reset at a protected destination");
                assertDenUnchanged(originalDestination, "Building Wands same-block destination reset");
                check(!(Boolean) placement.invoke(wand, destination.pos(), Blocks.STONE.defaultBlockState()),
                        "Wands accepted replacement of a protected destination");
                assertDenUnchanged(originalDestination, "Building Wands destination replacement");
                BlockPos ordinary = stone.offset(8, 0, 0);
                check(overworld.isEmptyBlock(ordinary), "The ordinary Wands placement control must begin empty");
                check((Boolean) placement.invoke(wand, ordinary, Blocks.STONE.defaultBlockState())
                                && overworld.getBlockState(ordinary).is(Blocks.STONE),
                        "The real Wands ordinary placement control failed");
                pass("actual_building_wands_destination_guard", "The real placement handler rejected protected replacement and same-block active/reset-property changes while preserving the same entity and serialized NBT; ordinary stone placement succeeded with a real diamond wand context.");
            } finally {
                KeeperService.apply(server, previous, KeeperService.revision());
            }
        }

        private void cloneCommands() throws IOException, CommandSyntaxException {
            KeeperValues previous = KeeperService.values();
            opFixture();
            CommandSourceStack commandSource = player.createCommandSourceStack().withLevel(overworld).withSuppressedOutput();
            try {
                for (int index = 0; index < 12; index++) {
                    prepareOrdinaryFixture(clonePos(index), clonePos(index).east());
                }
                set(true, false, Map.of(OVERWORLD, 1, END, 1));
                Fixture protectedSource = crystal(clonePos(0), false);
                ((RaidCrystalBlockEntity) overworld.getBlockEntity(protectedSource.pos())).setClears(7);
                DenSnapshot sourceBefore = snapshotDen(protectedSource);
                BlockPos emptyTarget = clonePos(1);
                overworld.setBlock(emptyTarget.below(), Blocks.STONE.defaultBlockState(), 3);
                for (String mode : List.of("normal", "move")) {
                    denyClone(commandSource, protectedSource.pos(), protectedSource.pos(), emptyTarget, "replace " + mode);
                    assertDenUnchanged(sourceBefore, "Protected-source clone " + mode);
                    check(overworld.isEmptyBlock(emptyTarget), "Rejected source clone created a destination copy");
                }
                pass("clone_protected_source", "Actual OP-level-2 command dispatcher rejected both normal copy and MOVE of a protected crystal before mutation; original state/entity/NBT stayed identical and the target stayed empty.");

                set(true, true, Map.of(OVERWORLD, 1, END, 1));
                Fixture ordinarySource = crystal(clonePos(2), false);
                ((RaidCrystalBlockEntity) overworld.getBlockEntity(ordinarySource.pos())).setClears(3);
                Fixture protectedTarget = crystal(clonePos(3), true);
                ((RaidCrystalBlockEntity) overworld.getBlockEntity(protectedTarget.pos())).setClears(23);
                DenSnapshot ordinaryBefore = snapshotDen(ordinarySource);
                DenSnapshot destinationBefore = snapshotDen(protectedTarget);
                check(!KeeperProtection.isProtected(overworld, ordinarySource.pos(), ordinaryBefore.state()),
                        "Destination-clone fixture source must be unprotected");
                for (String mode : List.of("normal", "move")) {
                    denyClone(commandSource, ordinarySource.pos(), ordinarySource.pos(), protectedTarget.pos(), "replace " + mode);
                    assertDenUnchanged(ordinaryBefore, "Protected-destination clone source " + mode);
                    assertDenUnchanged(destinationBefore, "Protected-destination clone target " + mode);
                }

                BlockPos firstSource = clonePos(4);
                overworld.setBlock(firstSource, Blocks.STONE.defaultBlockState(), 3);
                overworld.setBlock(firstSource.east(), Blocks.DIRT.defaultBlockState(), 3);
                BlockPos firstTarget = clonePos(5);
                overworld.setBlock(firstTarget.below(), Blocks.STONE.defaultBlockState(), 3);
                Fixture lateProtectedTarget = crystal(firstTarget.east(), true);
                DenSnapshot lateBefore = snapshotDen(lateProtectedTarget);
                denyClone(commandSource, firstSource, firstSource.east(), firstTarget, "replace move");
                check(overworld.getBlockState(firstSource).is(Blocks.STONE)
                                && overworld.getBlockState(firstSource.east()).is(Blocks.DIRT)
                                && overworld.isEmptyBlock(firstTarget),
                        "MOVE mutated an earlier ordinary position before rejecting a later protected destination");
                assertDenUnchanged(lateBefore, "Late protected clone destination");
                pass("clone_protected_destination", "Normal and MOVE commands preserved protected target NBT and ordinary sources. A two-block MOVE containing a later protected destination left every earlier source/target untouched.");

                BlockPos normalSource = clonePos(6);
                BlockPos normalTarget = clonePos(7);
                overworld.setBlock(normalSource, Blocks.STONE.defaultBlockState(), 3);
                overworld.setBlock(normalTarget.below(), Blocks.STONE.defaultBlockState(), 3);
                check(runClone(commandSource, normalSource, normalSource, normalTarget, "replace normal") == 1
                                && overworld.getBlockState(normalSource).is(Blocks.STONE)
                                && overworld.getBlockState(normalTarget).is(Blocks.STONE),
                        "Ordinary native clone control failed");

                BlockPos filteredSource = clonePos(8);
                overworld.setBlock(filteredSource, Blocks.STONE.defaultBlockState(), 3);
                Fixture excludedSource = crystal(filteredSource.east(), true);
                DenSnapshot excludedBefore = snapshotDen(excludedSource);
                BlockPos filteredTarget = clonePos(9);
                overworld.setBlock(filteredTarget.below(), Blocks.STONE.defaultBlockState(), 3);
                check(runClone(commandSource, filteredSource, filteredSource.east(), filteredTarget,
                        "filtered minecraft:stone normal") == 1, "Native filtered clone did not ignore an unselected protected source");
                check(overworld.getBlockState(filteredTarget).is(Blocks.STONE) && overworld.isEmptyBlock(filteredTarget.east()),
                        "Filtered clone copied an excluded protected source");
                assertDenUnchanged(excludedBefore, "Filtered-out protected source");

                BlockPos maskedSource = clonePos(10);
                overworld.setBlock(maskedSource, Blocks.STONE.defaultBlockState(), 3);
                overworld.setBlock(maskedSource.east().below(), Blocks.STONE.defaultBlockState(), 3);
                check(overworld.isEmptyBlock(maskedSource.east()), "Masked source's second block must be air");
                BlockPos maskedTarget = clonePos(11);
                overworld.setBlock(maskedTarget.below(), Blocks.STONE.defaultBlockState(), 3);
                Fixture ignoredTarget = crystal(maskedTarget.east(), true);
                DenSnapshot ignoredBefore = snapshotDen(ignoredTarget);
                check(runClone(commandSource, maskedSource, maskedSource.east(), maskedTarget, "masked normal") == 1,
                        "Native masked clone was incorrectly denied by an unselected air-to-protected mapping");
                check(overworld.getBlockState(maskedTarget).is(Blocks.STONE), "Masked ordinary position was not copied");
                assertDenUnchanged(ignoredBefore, "Masked-out protected destination");
                pass("clone_ordinary_filter_and_mask_controls", "Actual clone commands copied ordinary stone, honored a native filter that excluded a protected source, and honored masked air without touching its protected mapped destination.");
            } finally {
                server.getPlayerList().deop(player.getGameProfile());
                KeeperService.apply(server, previous, KeeperService.revision());
            }
        }

        private BlockPos clonePos(int index) {
            return helper.absolutePos(new BlockPos(2 + index * 4, 16, 2));
        }

        private void prepareOrdinaryFixture(BlockPos... positions) {
            for (BlockPos pos : positions) {
                BlockState before = overworld.getBlockState(pos);
                check(!KeeperProtection.isDen(before) && overworld.getBlockEntity(pos) == null,
                        "Disposable ordinary fixture collides with a den or block entity at " + pos);
                if (!before.isAir()) {
                    check(overworld.setBlock(pos, Blocks.AIR.defaultBlockState(), 3),
                            "Could not clear an ordinary disposable fixture cell at " + pos + ": " + before);
                }
                check(overworld.isEmptyBlock(pos), "Disposable ordinary fixture is not empty at " + pos);
            }
        }

        private int runClone(CommandSourceStack source, BlockPos first, BlockPos last, BlockPos destination,
                             String tail) throws CommandSyntaxException {
            return server.getCommands().getDispatcher().execute("clone " + coordinates(first) + " "
                    + coordinates(last) + " " + coordinates(destination) + " " + tail, source);
        }

        private void denyClone(CommandSourceStack source, BlockPos first, BlockPos last, BlockPos destination,
                               String tail) throws CommandSyntaxException {
            try {
                runClone(source, first, last, destination, tail);
            } catch (CommandSyntaxException denied) {
                check(denied.getRawMessage().getString().contains("protected raid den"),
                        "Clone failed for an unrelated native validation reason: " + denied.getMessage());
                return;
            }
            throw new GameTestAssertException("Clone command accepted a protected den: " + tail);
        }

        private DenSnapshot snapshotDen(Fixture fixture) {
            BlockEntity entity = fixture.level().getBlockEntity(fixture.pos());
            check(entity != null, "Cannot snapshot a missing fixture block entity");
            return new DenSnapshot(fixture.level(), fixture.pos(), fixture.level().getBlockState(fixture.pos()),
                    entity, entity.saveWithFullMetadata(fixture.level().registryAccess()));
        }

        private void assertDenUnchanged(DenSnapshot before, String operation) {
            check(before.level().getBlockState(before.pos()).equals(before.state())
                            && before.level().getBlockEntity(before.pos()) == before.entity()
                            && before.entity().saveWithFullMetadata(before.level().registryAccess()).equals(before.nbt()),
                    operation + " changed a den's state, entity identity or serialized NBT");
        }

        private String coordinates(BlockPos pos) {
            return pos.getX() + " " + pos.getY() + " " + pos.getZ();
        }

        private void startRaid() throws IOException {
            // Keep global natural generation disabled and crystals unbreakable: neither should disable playing a raid.
            set(false, false, Map.of(OVERWORLD, 0, END, 0));
            Fixture host = crystal(testPos(10), false);
            hostCrystal = (RaidCrystalBlockEntity) overworld.getBlockEntity(host.pos());
            check(hostCrystal != null, "Missing host crystal entity");
            bossRequest = CustomRaidRegistries.RAID_REGISTRY.requestRaidBoss(ResourceLocation.parse("cobblemonraiddens:magikarp"));
            helper.runAfterDelay(1, this::awaitBossAndHost);
        }

        private void awaitBossAndHost() {
            if (finished) return;
            try {
                if (!bossRequest.isDone()) {
                    check(++polls < 1000, "Timed out loading the real upstream Magikarp raid definition");
                    helper.runAfterDelay(1, this::awaitBossAndHost);
                    return;
                }
                RaidBoss boss = bossRequest.join().orElseThrow(() -> new IllegalStateException("The real upstream Magikarp raid is absent"));
                check(!boss.isAdventure(), "The chosen upstream baseline raid unexpectedly became an adventure");
                check(!CobblemonRaidDens.TIER_CONFIG.get(boss.getTier()).requiresKey() && boss.getKey().isEmpty(),
                        "This smoke fixture requires a no-key upstream baseline raid");
                hostedBossId = boss.getId();
                ((dev.anya.raidkeeper.gametest.mixin.NativeRaidAssignmentInvoker) hostCrystal)
                        .raidkeeper_tests$generateRaid(boss, overworld, hostCrystal.getBlockPos(), hostCrystal.getBlockState());
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                player.setPos(hostCrystal.getBlockPos().getX() + 0.5, hostCrystal.getBlockPos().getY() + 1,
                        hostCrystal.getBlockPos().getZ() + 1.5);
                battleFixture = NativeRaidBattleFixture.register(player);
                InteractionResult interaction = player.gameMode.useItemOn(player, overworld, ItemStack.EMPTY,
                        InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(hostCrystal.getBlockPos()),
                                Direction.UP, hostCrystal.getBlockPos(), false));
                session = RaidHelper.ACTIVE_RAIDS.get(hostCrystal.getUuid());
                check(interaction.consumesAction(), "Ordinary crystal interaction did not start the raid");
                check(session != null && !session.isFinished(), "No real active upstream RaidSession was created");
                check(session.getHost().equals(player.getUUID()), "The real raid host was not the test player");
                // Native RaidNode.run schedules even a single ordinary boss after 40 ticks, then
                // resolves it through the registry callback. Do not repeat hosting or spawn it here.
                hostPolls = 0;
                helper.runAfterDelay(1, this::awaitHostedRaidReady);
            } catch (Throwable failure) {
                fail(failure);
            }
        }

        private void awaitHostedRaidReady() {
            if (finished) return;
            try {
                hostPolls++;
                check(session != null && RaidHelper.ACTIVE_RAIDS.get(hostCrystal.getUuid()) == session,
                        "The original native hosted session disappeared before its boss became ready");
                check(!session.isFinished(), "The native session ended before its boss became ready: " + session.getRaidState());
                check(session.getHost().equals(player.getUUID()), "The native session changed its host while starting");
                ServerLevel raidLevel = ModDimensions.getRaidDimension(server);
                var active = session.getActive();
                var bossEntity = active == null ? null : active.getBossEntity();
                boolean participating = RaidJoinHelper.isParticipating(player, session.getRaid())
                        && session.getPlayers().contains(player);
                boolean teleported = raidLevel != null && player.serverLevel() == raidLevel;
                boolean bossPresent = raidLevel != null && bossEntity != null && !bossEntity.isRemoved()
                        && bossEntity.level() == raidLevel && raidLevel.getEntity(bossEntity.getId()) == bossEntity;
                if (!participating || !teleported || !bossPresent) {
                    check(hostPolls < MAX_NATIVE_HOST_TICKS,
                            "Timed out waiting for the native scheduled host lifecycle: polls=" + hostPolls
                                    + ", activeInstance=" + (active != null) + ", bossEntity=" + (bossEntity != null)
                                    + ", bossRegistered=" + bossPresent + ", participant=" + participating
                                    + ", teleported=" + teleported + ", playerDimension=" + player.level().dimension().location());
                    helper.runAfterDelay(1, this::awaitHostedRaidReady);
                    return;
                }
                check(hostCrystal.getRaidBoss() != null && hostCrystal.getRaidBoss().getId().equals(hostedBossId),
                        "The control addon changed the raid definition");
                pass("real_raid_host_and_session", "One normal server crystal interaction created a real upstream session. "
                        + "After " + hostPolls + " readiness polls, the upstream scheduled lifecycle had registered its "
                        + "Magikarp boss in the actual raid level, retained the host participant and teleported the host "
                        + "while spawning=false and can_break=false. No direct boss spawning was called. "
                        + "This record covers hosting; native battle initialization is checked separately.");
                set(false, true, Map.of(OVERWORLD, 0, END, 0));
                FakePlayer outside = new FakePlayer(overworld, new GameProfile(UUID.fromString("23ba5791-54b7-4f92-b2fc-e296ed5b4924"), "KeeperBreakProbe"));
                outside.setGameMode(GameType.SURVIVAL);
                outside.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_PICKAXE));
                check(!outside.gameMode.destroyBlock(hostCrystal.getBlockPos()), "A live hosted crystal was breakable after enabling ordinary breaking");
                check(overworld.getBlockEntity(hostCrystal.getBlockPos()) == hostCrystal, "A live hosted crystal lost its block entity");
                pass("live_session_protection", "The real active host crystal resisted a separate server player's destruction attempt with ordinary breaking enabled.");
                protectActualRaidHome();
                battleFixture.begin(helper, session, () -> {
                    pass("native_battle_started", NativeRaidBattleFixture.SCOPE);
                    complete();
                }, this::fail);
            } catch (Throwable failure) {
                fail(failure);
            }
        }

        private void protectActualRaidHome() {
            var region = RaidRegionHelper.getRegion(hostCrystal.getUuid());
            check(region != null, "The real upstream raid region is missing");
            raidHome = region.centre();
            ServerLevel raidLevel = ModDimensions.getRaidDimension(server);
            BlockEntity beforeEntity = raidLevel.getBlockEntity(raidHome);
            check(raidLevel.getBlockState(raidHome).getBlock() instanceof RaidHomeBlock && beforeEntity != null,
                    "The real upstream raid did not place its home block and entity");
            opFixture();
            player.setGameMode(GameType.CREATIVE);
            try {
                check(!player.gameMode.destroyBlock(raidHome), "A creative operator destroyed the real raid home block");
                raidLevel.removeBlockEntity(raidHome);
                raidLevel.removeBlock(raidHome, false);
                raidLevel.getChunkAt(raidHome).setBlockState(raidHome, Blocks.AIR.defaultBlockState(), false);
                check(raidLevel.getBlockEntity(raidHome) == beforeEntity,
                        "A protected raid home block lost its original entity");
                check(raidLevel.getBlockState(raidHome).getBlock() instanceof RaidHomeBlock,
                        "A protected raid home block was replaced");
            } finally {
                player.setGameMode(GameType.SURVIVAL);
                server.getPlayerList().deop(player.getGameProfile());
            }
            pass("real_raid_home_protection", "The genuine upstream home block survived creative-operator destruction and ordinary relocation/removal paths while ordinary breaking was enabled.");
        }

        private Fixture crystal(BlockPos pos, boolean adventure) {
            prepareOrdinaryFixture(pos, pos.below());
            overworld.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
            BlockState state = ModBlocks.RAID_CRYSTAL_BLOCK.value().defaultBlockState()
                    .setValue(RaidCrystalBlock.ACTIVE, false)
                    .setValue(RaidCrystalBlock.CAN_RESET, false)
                    .setValue(RaidCrystalBlock.IS_NATURAL, false)
                    .setValue(RaidCrystalBlock.IS_ADVENTURE, adventure);
            check(overworld.setBlock(pos, state, 3), "Could not place disposable crystal fixture at " + pos);
            Fixture fixture = new Fixture(overworld, pos);
            fixtures.add(fixture);
            check(overworld.getBlockEntity(pos) instanceof RaidCrystalBlockEntity, "Fixture lacks real upstream block entity");
            return fixture;
        }

        private void set(boolean spawning, boolean breakable, Map<String, Integer> rates) throws IOException {
            // Isolate each probe explicitly. Omitting Overworld would restore its native
            // startup default (256); it does not mean a persisted disabled Overworld policy.
            Map<String, Integer> fixtureRates = new java.util.LinkedHashMap<>(rates);
            fixtureRates.putIfAbsent(OVERWORLD, 0);
            KeeperValues values = new KeeperValues(spawning, breakable, fixtureRates,
                    Map.of(OVERWORLD, ONLY_TWO, END, ONLY_FOUR));
            KeeperService.apply(server, values, KeeperService.revision());
            check(values.equals(KeeperService.storedValues()), "Production apply changed the requested stored controls");
            check(values.equals(KeeperService.values()), "Production apply returned different settings");
            check(CobblemonRaidDens.CONFIG.enable_spawning == spawning && CobblemonRaidDens.CONFIG.can_break == breakable,
                    "Native upstream config did not receive effective booleans");
        }

        private void opFixture() {
            // GameTestServer may report a zero default op level. Use its actual op list with an explicit
            // level instead of overriding ServerPlayer.hasPermissions or weakening production checks.
            server.getPlayerList().getOps().add(new ServerOpListEntry(player.getGameProfile(), 2, false));
        }

        private BlockPos testPos(int index) {
            return helper.absolutePos(new BlockPos(2 + index * 3, 2, 2));
        }

        private BlockPos endPos(int index) {
            // An isolated pad on the central island. This does not infer terrain-generation density.
            return new BlockPos(32 + index * 3, 160, 32);
        }

        private void readPersistence() throws IOException {
            check(Files.exists(MARKER), "No persistence marker from a preceding successful JVM exists");
            JsonObject marker = JsonParser.parseString(Files.readString(MARKER)).getAsJsonObject();
            KeeperValues expected = KeeperValues.fromJson(marker.getAsJsonObject("expectedRaw"));
            KeeperValues expectedEffective = KeeperValues.fromJson(marker.getAsJsonObject("expectedEffective"));
            KeeperValues restore = KeeperValues.fromJson(marker.getAsJsonObject("original"));
            original = restore;
            check(!expected.spawnRates().containsKey(OVERWORLD) && !expected.tierWeights().containsKey(OVERWORLD),
                    "The preceding JVM sentinel must omit the Overworld overrides");
            check(expectedEffective.equals(KeeperService.storedValues()),
                    "Native startup did not serialize its merged effective control maps as expected");
            check(expectedEffective.equals(KeeperService.values()), "New JVM did not load the expected native effective settings");
            check(!CobblemonRaidDens.CONFIG.enable_spawning && !CobblemonRaidDens.CONFIG.can_break,
                    "New JVM native config ignored persisted booleans");
            check(CobblemonRaidDens.CONFIG.dimension_spawn_rate.get(OVERWORLD) == 256
                            && CobblemonRaidDens.CONFIG.dimension_spawn_rate.get(END) == 17
                            && CobblemonRaidDens.CONFIG.dimension_spawn_rate.get(ABSENT) == 23,
                    "New JVM did not retain native Overworld defaults and the persisted custom rates");
            JsonObject snapshot = KeeperService.snapshot(server, "Restart default inheritance probe", false);
            check(snapshot.getAsJsonObject("spawnRates").get(OVERWORLD).getAsInt() == 256
                            && snapshot.getAsJsonObject("tierWeights").has(OVERWORLD),
                    "Restart snapshot does not reflect the default overrides written by native startup");
            for (int i = 0; i < 7; i++)
                check(CobblemonRaidDens.CONFIG.dimension_tier_weights.get(OVERWORLD)[i]
                                == KeeperValues.defaultsWeights().get(i),
                        "Restart did not retain the native Overworld tier defaults");
            pass("separate_jvm_persistence", "A new JVM used the actual native load-then-save path: the previously omitted Overworld "
                    + "overrides became rate 256 and the seven native default tier weights, and native startup wrote those defaults "
                    + "into the file/snapshot. Explicit End rate 17, absent-dimension rate 23 and End tier override persisted. "
                    + "This native startup normalization is distinct from Keeper reload, which preserves raw file bytes.");
            float startupHardness = ModBlocks.RAID_CRYSTAL_BLOCK.value().defaultDestroyTime();
            check(startupHardness < 0, "The can_break=false startup must initialize the real native crystal as unbreakable");
            KeeperValues enableOrdinaryBreaking = new KeeperValues(expected.enableSpawning(), true,
                    expected.spawnRates(), expected.tierWeights());
            try {
                KeeperService.apply(server, enableOrdinaryBreaking, KeeperService.revision());
                check(KeeperService.values().canBreak() && CobblemonRaidDens.CONFIG.can_break,
                        "Live ordinary-breaking enable did not reach the active native config");
                check(KeeperService.snapshot(server, "", false).get("restartRequired").getAsBoolean(),
                        "The real startup hardness requires a restart warning after live ordinary-breaking enable");
                check(ModBlocks.RAID_CRYSTAL_BLOCK.value().defaultDestroyTime() == startupHardness,
                        "Live settings unexpectedly rewrote the native startup-only block hardness");
            } finally {
                KeeperService.apply(server, expected, KeeperService.revision());
            }
            pass("real_startup_hardness_restart_warning", "After a separate JVM started with native can_break=false and negative crystal hardness, the real apply path enabled ordinary breaking and snapshot.restartRequired became true while the actual native hardness remained negative. The persisted sentinel values were restored afterward.");
        }

        private void complete() {
            try {
                cleanupWorld();
                if (phase.equals("persist-write")) {
                    KeeperValues sentinel = new KeeperValues(false, false,
                            Map.of(END, 17, ABSENT, 23), Map.of(END, ONLY_FOUR));
                    KeeperValues effective = new KeeperValues(false, false,
                            Map.of(OVERWORLD, 256, END, 17, ABSENT, 23),
                            Map.of(OVERWORLD, KeeperValues.defaultsWeights(), END, ONLY_FOUR));
                    JsonObject marker = new JsonObject();
                    marker.add("original", original.toJson());
                    marker.add("expectedRaw", sentinel.toJson());
                    marker.add("expectedEffective", effective.toJson());
                    Files.writeString(MARKER, new GsonBuilder().setPrettyPrinting().create().toJson(marker));
                    KeeperService.apply(server, sentinel, KeeperService.revision());
                    check(sentinel.equals(KeeperService.storedValues()) && effective.equals(KeeperService.values()),
                            "Saved sentinel did not match the native restart projection before shutdown");
                    leavePersistence = true;
                    pass("persistence_written", "Raw sentinel omits Overworld rate/weight overrides and retains explicit End/absent-dimension controls. "
                            + "The active native defaults were checked before shutdown; independent second-JVM verification is still pending.");
                } else {
                    restoreSettings();
                    if (phase.equals("persist-read")) Files.delete(MARKER);
                }
                writeReport("passed", null);
                finished = true;
                helper.succeed();
            } catch (Throwable failure) {
                fail(failure);
            }
        }

        private void cleanupWorld() throws IOException {
            try {
                if (session != null) {
                    UUID raidId = session.getRaid();
                    session.closeRaid(server, true);
                    session = null;
                    check(!RaidHelper.ACTIVE_RAIDS.containsKey(raidId), "Native cancellation left the real session active");
                    check(RaidRegionHelper.getRegion(raidId) == null, "Native cancellation left its region allocated");
                    if (player != null) check(!RaidJoinHelper.isParticipating(player, false), "Native cancellation left the host registered");
                    if (raidHome != null) {
                        ServerLevel raidLevel = ModDimensions.getRaidDimension(server);
                        check(raidLevel.isEmptyBlock(raidHome) && raidLevel.getBlockEntity(raidHome) == null,
                                "Keeper protection interfered with the native region cleanup");
                        pass("native_raid_cleanup", "Native session cancellation cleared its real protected home block/entity, participant registration, active session and allocated region.");
                    }
                }
            } finally {
                // Native actor lookup must remain available until cancellation finishes. Even a failed
                // cleanup assertion must release only the battle fixture's party/player registration.
                if (battleFixture != null) {
                    try { battleFixture.close(); }
                    finally { battleFixture = null; }
                }
            }
            if (player != null) {
                RaidJoinHelper.removeFromQueue(player, true);
                server.getPlayerList().deop(player.getGameProfile());
            }
            if (original != null) {
                KeeperService.apply(server, new KeeperValues(false, true, Map.of(), original.tierWeights()), KeeperService.revision());
            }
            for (Fixture fixture : fixtures) {
                BlockState state = fixture.level().getBlockState(fixture.pos());
                if (!(state.getBlock() instanceof RaidCrystalBlock)) continue;
                if (fixture.level().getBlockEntity(fixture.pos()) instanceof RaidCrystalBlockEntity den) den.closeRaid();
                fixture.level().setBlock(fixture.pos(), state.setValue(RaidCrystalBlock.IS_ADVENTURE, false)
                        .setValue(RaidCrystalBlock.ACTIVE, false), 2);
                fixture.level().removeBlock(fixture.pos(), false);
            }
            fixtures.clear();
        }

        private void restoreSettings() throws IOException {
            if (original != null && !leavePersistence) KeeperService.apply(server, original, KeeperService.revision());
        }

        private void pass(String check, String scope) {
            record(check, "passed", scope);
        }

        private void record(String check, String status, String scope) {
            JsonObject item = new JsonObject();
            item.addProperty("check", check);
            item.addProperty("status", status);
            item.addProperty("scope", scope);
            evidence.add(item);
            LOG.info("RAIDKEEPER_TEST_{} {} — {}", status.toUpperCase(java.util.Locale.ROOT), check, scope);
        }

        private void fail(Throwable failure) {
            if (finished) throw new GameTestAssertException("Raid Keeper integration failed: " + failure);
            finished = true;
            if (phase.equals("dimension-boundary")) DimensionGenerationObservation.stop();
            leavePersistence = false;
            LOG.error("RAIDKEEPER_TEST_FAIL", failure);
            try { cleanupWorld(); } catch (Throwable cleanup) { failure.addSuppressed(cleanup); }
            try { restoreSettings(); } catch (Throwable cleanup) { failure.addSuppressed(cleanup); }
            if (phase.equals("persist-write")) {
                try { Files.deleteIfExists(MARKER); } catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            }
            try { writeReport("failed", failure.toString()); }
            catch (IOException reporting) { LOG.error("Could not write the GameTest evidence file", reporting); }
            throw new GameTestAssertException("Raid Keeper integration failed: " + failure);
        }

        private void writeReport(String status, String error) throws IOException {
            JsonObject report = new JsonObject();
            report.addProperty("status", status);
            report.addProperty("phase", phase);
            report.addProperty("minecraft", PackagedRuntimeProbe.loadedVersion("minecraft"));
            report.addProperty("raidDens", PackagedRuntimeProbe.loadedVersion("cobblemonraiddens"));
            report.add("runtime_identity", PackagedRuntimeProbe.latest());
            report.add("checks", evidence);
            if (phase.equals("dimension-boundary")) {
                report.addProperty("repository",System.getenv("GITHUB_REPOSITORY"));
                report.addProperty("run_id",System.getenv("GITHUB_RUN_ID"));
                report.addProperty("commit",System.getenv("GITHUB_SHA"));
                report.addProperty("run_url","https://github.com/"+System.getenv("GITHUB_REPOSITORY")+"/actions/runs/"+System.getenv("GITHUB_RUN_ID"));
                dimensionBoundary.add("modes",dimensionModes.deepCopy()); report.add("dimension_boundary",dimensionBoundary.deepCopy());
            }
            if (error != null) report.addProperty("error", error);
            JsonArray limits = new JsonArray();
            if (phase.equals("dimension-boundary")) {
                limits.add("Headless natural biome-decoration check in the existing synthetic raidkeeper_tests:noise_probe dimension. No rendered client and no new screenshot.");
                limits.add("Only rate 1 versus rate 0 with global generation enabled. The positive control and passive pre-RNG denial observations distinguish policy denial from random non-spawn. No feature is manually invoked and no second generator is added.");
                limits.add("No private/archived preset, actual Overworld/End/Aether/Eternal Starlight generation claim, Carry On/claims parity, permission, restart, UI, raid or reconnect replay. Previous evidence retains its exact original candidate/run scope.");
            } else {
            limits.add("Direct configured-feature checks are distinct from the fresh-chunk checks. Natural Overworld-biome decoration runs in the test-only noise_probe dimension; the actual minecraft:overworld generator is recorded separately at bootstrap.");
            limits.add("The generic claim-event fixture is separate from actual_opac_claim_protection, which runs only with Open Parties and Claims 0.33.0 installed and otherwise records a skip. Carry On is invoked through the official 2.2.6 server handler with a test-only observation point; the separately supplied custom player-stacking/portal-fix binary and client keybind/UI behavior are not runtime-tested.");
            limits.add("Aether and Eternal Starlight generation is tested only when their actual dimensions are loaded; absent dimensions have explicit skipped records.");
            limits.add("The real raid checks use a registered FakePlayer and native server handlers. A native_battle_started pass requires actual Showdown initialization and Pokemon send-out; client login/packet transport, battle victory and rewards are not tested.");
            }
            report.add("limitations", limits);
            Files.writeString(RESULT, new GsonBuilder().setPrettyPrinting().create().toJson(report));
        }
    }

    /** A separate protection listener, intentionally not part of production policy. */
    public static final class ClaimDenyFixture {
        private final ServerLevel level;
        private final BlockPos pos;
        private int seen;

        private ClaimDenyFixture(ServerLevel level, BlockPos pos) {
            this.level = level;
            this.pos = pos;
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public void onBreak(BlockEvent.BreakEvent event) {
            if (event.getLevel() == level && event.getPos().equals(pos)) {
                seen++;
                event.setCanceled(true);
            }
        }
    }

    private record Fixture(ServerLevel level, BlockPos pos) {}

    private record DenSnapshot(ServerLevel level, BlockPos pos, BlockState state, BlockEntity entity, CompoundTag nbt) {}

    private record DecorationJob(ServerLevel level, boolean spawning, int rate, int limit, String mode, String scope) {}

    /** Read-only native base columns, without consulting actual world blocks or requesting chunks. */
    private static final class NativeBaseColumns implements BlockGetter {
        private final ServerLevel level;
        private final ChunkGenerator generator;
        private final RandomState random;
        private final Map<Long, NoiseColumn> columns = new HashMap<>();

        private NativeBaseColumns(ServerLevel level) {
            this.level = level;
            this.generator = level.getChunkSource().getGenerator();
            this.random = level.getChunkSource().randomState();
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return column(pos.getX(), pos.getZ()).getBlock(pos.getY());
        }

        private NoiseColumn column(int x, int z) {
            long key = ((long) x << 32) ^ (z & 0xffffffffL);
            return columns.computeIfAbsent(key, ignored -> generator.getBaseColumn(x, z, level, random));
        }

        private int firstAirAboveSurface(int x, int z) {
            NoiseColumn nativeColumn = column(x, z);
            for (int y = level.getMaxBuildHeight() - 1; y >= level.getMinBuildHeight(); y--) {
                if (!nativeColumn.getBlock(y).isAir()) return y + 1;
            }
            return level.getMinBuildHeight();
        }

        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public int getHeight() { return level.getHeight(); }
        @Override public int getMinBuildHeight() { return level.getMinBuildHeight(); }
    }

    private static final class TerrainProbe {
        private int samples;
        private int viable;
        private int voidColumns;
        private int fluidColumns;
        private int headroomRejected;
        private int supportRejected;
        private int biomeRejected;
        private final Set<Integer> rows = new LinkedHashSet<>();
        private final Set<Integer> columns = new LinkedHashSet<>();
        private final Set<String> biomes = new LinkedHashSet<>();
        private final List<String> validExamples = new ArrayList<>();
        private final List<String> invalidExamples = new ArrayList<>();

        private boolean suitable() { return viable >= 4 && rows.size() >= 2 && columns.size() >= 2; }

        private String describe() {
            return "samples=" + samples + ", viable=" + viable + ", viableRows=" + rows.size()
                    + ", viableColumns=" + columns.size() + ", rejects[void=" + voidColumns + ", fluid=" + fluidColumns
                    + ", headroom=" + headroomRejected + ", support=" + supportRejected + ", biome=" + biomeRejected
                    + "], biomes=" + biomes + ", supportedExamples=" + validExamples + ", rejectedExamples=" + invalidExamples;
        }
    }

    private static final class DecorationRun {
        private final DecorationJob job;
        private final int baseX;
        private final int baseZ;
        private int chunks;
        private int crystals;

        private DecorationRun(DecorationJob job, int baseX, int baseZ) {
            this.job = job;
            this.baseX = baseX;
            this.baseZ = baseZ;
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new GameTestAssertException(message);
    }
}
