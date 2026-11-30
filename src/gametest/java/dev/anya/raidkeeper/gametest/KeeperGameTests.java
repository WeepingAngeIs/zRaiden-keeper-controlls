package dev.anya.raidkeeper.gametest;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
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
import dev.anya.raidkeeper.server.KeeperProtection;
import dev.anya.raidkeeper.server.KeeperService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
    private static final Path RESULT = Path.of("raidkeeper-gametest-results.json");
    private static final Path MARKER = Path.of("raidkeeper-gametest-persistence.json");

    @GameTest(template = "empty", timeoutTicks = 1800, batch = "raidkeeper_serial")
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
        private KeeperValues original;
        private FakePlayer player;
        private RaidCrystalBlockEntity hostCrystal;
        private CompletableFuture<Optional<RaidBoss>> bossRequest;
        private RaidSession session;
        private BlockPos raidHome;
        private int polls;
        private boolean finished;
        private boolean leavePersistence;

        private Scenario(GameTestHelper helper) {
            this.helper = helper;
            this.server = helper.getLevel().getServer();
            this.overworld = server.overworld();
            this.end = server.getLevel(Level.END);
        }

        private void start() {
            try {
                check(end != null, "Vanilla End must be available in the disposable server");
                original = KeeperService.values();
                check(original != null, "Keeper must have loaded the existing native config");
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
                server.getPlayerList().op(player.getGameProfile());
                try {
                    check(KeeperService.authorized(player), "The disposable OP player must be authorized to edit settings");
                } finally {
                    server.getPlayerList().deop(player.getGameProfile());
                }
                pass("permissions", "Ordinary player denied and OP authorized by the production server permission check; packets are not simulated here.");
                generationAndWeights();
                configReloadAndRevision();
                protectionAndClaims();
                startRaid();
            } catch (Throwable failure) {
                fail(failure);
            }
        }

        private void generationAndWeights() throws IOException {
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
        }

        private void protectionAndClaims() throws IOException {
            set(true, false, Map.of(OVERWORLD, 1, END, 1));
            Fixture locked = crystal(testPos(6), false);
            BlockEntity beforeEntity = overworld.getBlockEntity(locked.pos());
            check(KeeperProtection.isProtected(overworld, locked.pos(), overworld.getBlockState(locked.pos())), "Unbreakable setting did not protect the crystal");
            check(!player.gameMode.destroyBlock(locked.pos()), "ServerPlayerGameMode accepted protected crystal breaking");
            check(overworld.getBlockEntity(locked.pos()) == beforeEntity, "Failed break altered the crystal block entity");
            server.getPlayerList().op(player.getGameProfile());
            player.setGameMode(GameType.CREATIVE);
            try {
                check(!player.gameMode.destroyBlock(locked.pos()), "A creative operator bypassed protected crystal breaking");
            } finally {
                player.setGameMode(GameType.SURVIVAL);
                server.getPlayerList().deop(player.getGameProfile());
            }
            overworld.removeBlockEntity(locked.pos());
            check(overworld.getBlockEntity(locked.pos()) == beforeEntity, "Carry-style preliminary block entity removal bypassed protection");
            overworld.removeBlock(locked.pos(), false);
            check(overworld.getBlockState(locked.pos()).getBlock() instanceof RaidCrystalBlock, "Carry-style removeBlock bypassed protection");
            overworld.getChunkAt(locked.pos()).setBlockState(locked.pos(), Blocks.AIR.defaultBlockState(), false);
            check(overworld.getBlockState(locked.pos()).getBlock() instanceof RaidCrystalBlock, "Direct LevelChunk replacement bypassed protection");
            pass("protected_break_and_relocation", "Actual server destroyBlock (including creative operator), Level.removeBlockEntity, Level.removeBlock and LevelChunk.setBlockState paths preserved the same crystal entity. This is a removal-path fixture, not a Carry On UI test.");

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

            Fixture adventure = crystal(testPos(8), true);
            check(KeeperProtection.isProtected(overworld, adventure.pos(), overworld.getBlockState(adventure.pos())), "Adventure crystal was not protected while can_break=true");
            check(!player.gameMode.destroyBlock(adventure.pos()), "Adventure crystal broke while ordinary crystals were enabled");
            check(overworld.getBlockState(adventure.pos()).getBlock() instanceof RaidCrystalBlock, "Adventure crystal disappeared");
            pass("adventure_protection", "Actual server destruction was rejected for an adventure-marked crystal while ordinary breaking was enabled.");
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
                hostCrystal.generateRaidBoss(boss, overworld, hostCrystal.getBlockPos(), hostCrystal.getBlockState(), false);
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                player.setPos(hostCrystal.getBlockPos().getX() + 0.5, hostCrystal.getBlockPos().getY() + 1,
                        hostCrystal.getBlockPos().getZ() + 1.5);
                InteractionResult interaction = player.gameMode.useItemOn(player, overworld, ItemStack.EMPTY,
                        InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(hostCrystal.getBlockPos()),
                                Direction.UP, hostCrystal.getBlockPos(), false));
                session = RaidHelper.ACTIVE_RAIDS.get(hostCrystal.getUuid());
                check(interaction.consumesAction(), "Ordinary crystal interaction did not start the raid");
                check(session != null && !session.isFinished(), "No real active upstream RaidSession was created");
                check(session.getHost().equals(player.getUUID()), "The real raid host was not the test player");
                check(session.getActive() != null && session.getActive().getBossEntity() != null, "The upstream raid did not spawn its real boss entity");
                check(RaidJoinHelper.isParticipating(player, false), "The upstream participant registry did not register the host");
                check(player.serverLevel() == ModDimensions.getRaidDimension(server), "The host was not teleported to the actual raid dimension");
                check(hostCrystal.getRaidBoss().getId().equals(boss.getId()), "The control addon changed the raid definition");
                pass("real_raid_host_and_session", "Normal server crystal interaction created a real upstream session, spawned its Magikarp boss, registered the host and teleported to the upstream raid dimension while spawning=false and can_break=false. No turn-based battle, victory or reward is claimed.");
                set(false, true, Map.of(OVERWORLD, 0, END, 0));
                FakePlayer outside = new FakePlayer(overworld, new GameProfile(UUID.fromString("23ba5791-54b7-4f92-b2fc-e296ed5b4924"), "KeeperBreakProbe"));
                outside.setGameMode(GameType.SURVIVAL);
                outside.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_PICKAXE));
                check(!outside.gameMode.destroyBlock(hostCrystal.getBlockPos()), "A live hosted crystal was breakable after enabling ordinary breaking");
                check(overworld.getBlockEntity(hostCrystal.getBlockPos()) == hostCrystal, "A live hosted crystal lost its block entity");
                pass("live_session_protection", "The real active host crystal resisted a separate server player's destruction attempt with ordinary breaking enabled.");
                protectActualRaidHome();
                complete();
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
            server.getPlayerList().op(player.getGameProfile());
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
            KeeperValues values = new KeeperValues(spawning, breakable, rates,
                    Map.of(OVERWORLD, ONLY_TWO, END, ONLY_FOUR));
            KeeperService.apply(server, values, KeeperService.revision());
            check(values.equals(KeeperService.values()), "Production apply returned different settings");
            check(CobblemonRaidDens.CONFIG.enable_spawning == spawning && CobblemonRaidDens.CONFIG.can_break == breakable,
                    "Native upstream config did not receive effective booleans");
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
            KeeperValues expected = KeeperValues.fromJson(marker.getAsJsonObject("expected"));
            KeeperValues restore = KeeperValues.fromJson(marker.getAsJsonObject("original"));
            check(expected.equals(KeeperService.values()), "New JVM did not load the persisted native settings");
            check(!CobblemonRaidDens.CONFIG.enable_spawning && !CobblemonRaidDens.CONFIG.can_break,
                    "New JVM native config ignored persisted booleans");
            check(CobblemonRaidDens.CONFIG.dimension_spawn_rate.get(OVERWORLD) == 17,
                    "New JVM native config ignored persisted custom rate");
            original = restore;
            pass("separate_jvm_persistence", "A new JVM loaded the exact sentinel values saved by the previous successful GameTest process.");
            Files.delete(MARKER);
        }

        private void complete() {
            try {
                cleanupWorld();
                if (phase.equals("persist-write")) {
                    KeeperValues sentinel = new KeeperValues(false, false,
                            Map.of(OVERWORLD, 17, END, 0, ABSENT, 23), Map.of(OVERWORLD, ONLY_TWO, END, ONLY_FOUR));
                    JsonObject marker = new JsonObject();
                    marker.add("original", original.toJson());
                    marker.add("expected", sentinel.toJson());
                    Files.writeString(MARKER, new GsonBuilder().setPrettyPrinting().create().toJson(marker));
                    KeeperService.apply(server, sentinel, KeeperService.revision());
                    leavePersistence = true;
                    pass("persistence_written", "Sentinel settings saved for the next separate-JVM persist-read phase; restart verification is still pending.");
                } else {
                    restoreSettings();
                }
                writeReport("passed", null);
                finished = true;
                helper.succeed();
            } catch (Throwable failure) {
                fail(failure);
            }
        }

        private void cleanupWorld() throws IOException {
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
            JsonObject item = new JsonObject();
            item.addProperty("check", check);
            item.addProperty("status", "passed");
            item.addProperty("scope", scope);
            evidence.add(item);
            LOG.info("RAIDKEEPER_TEST_PASS {} — {}", check, scope);
        }

        private void fail(Throwable failure) {
            if (finished) throw new GameTestAssertException("Raid Keeper integration failed: " + failure);
            finished = true;
            LOG.error("RAIDKEEPER_TEST_FAIL", failure);
            try { cleanupWorld(); } catch (Throwable cleanup) { failure.addSuppressed(cleanup); }
            try { restoreSettings(); } catch (Throwable cleanup) { failure.addSuppressed(cleanup); }
            try { writeReport("failed", failure.toString()); }
            catch (IOException reporting) { LOG.error("Could not write the GameTest evidence file", reporting); }
            throw new GameTestAssertException("Raid Keeper integration failed: " + failure);
        }

        private void writeReport(String status, String error) throws IOException {
            JsonObject report = new JsonObject();
            report.addProperty("status", status);
            report.addProperty("phase", phase);
            report.addProperty("minecraft", "1.21.1");
            report.addProperty("raidDens", "0.14.4+1.21.1");
            report.add("checks", evidence);
            if (error != null) report.addProperty("error", error);
            JsonArray limits = new JsonArray();
            limits.add("Feature checks invoke the registered configured feature directly on real levels, not full new-chunk decoration.");
            limits.add("Claim and relocation checks exercise actual event/removal paths with fixtures, not installed third-party claim or Carry On mods.");
            limits.add("Aether and Eternal Starlight are not installed by this suite; absent optional dimensions are tested.");
            limits.add("The real raid smoke check covers host/session/boss/teleport, not turn-based battle completion or rewards.");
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

    private static void check(boolean condition, String message) {
        if (!condition) throw new GameTestAssertException(message);
    }
}
