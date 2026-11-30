package dev.anya.raidkeeper.gametest;

import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.api.battles.model.PokemonBattle;
import com.cobblemon.mod.common.api.pokemon.PokemonProperties;
import com.cobblemon.mod.common.api.storage.party.PlayerPartyStore;
import com.cobblemon.mod.common.battles.BattleRegistry;
import com.cobblemon.mod.common.battles.actor.PlayerBattleActor;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.cobblemon.mod.common.util.PlayerExtensionsKt;
import com.necro.raid.dens.common.network.packets.RaidChallengePacket;
import com.necro.raid.dens.common.party.RaidStoreFactory;
import com.necro.raid.dens.common.raids.RaidInstance;
import com.necro.raid.dens.common.raids.RaidSession;
import com.necro.raid.dens.common.raids.RaidState;
import com.necro.raid.dens.common.util.IRaidBattle;
import com.necro.raid.dens.common.util.RaidUtils;
import dev.anya.raidkeeper.gametest.mixin.PlayerListAccessor;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/** Real native battle code with a registered fake player; no logged-in client or packet transport is simulated. */
public final class NativeRaidBattleFixture implements AutoCloseable {
    public static final String SCOPE = "After the native boss entity tick established its sent-out state, "
            + "the native RaidChallengePacket handler accepted a real party Pokemon, "
            + "registered the same battle in RaidInstance and BattleRegistry with a resolvable PlayerBattleActor, "
            + "and reached started/not-ended plus a first turn or player request and a real Pokemon send-out. "
            + "This is a registered FakePlayer server/Showdown fixture with no negotiated client channels; "
            + "a test-only capability probe returns false while native packet sends remain no-ops. "
            + "An owned temporary chunk ticket enables ordinary entity ticks around the boss and nearby send-out; "
            + "the fixture never ticks entities directly or writes their active state. "
            + "When OPAC is installed, its native server login handlers initialize the registered fixture player's "
            + "real scheduler tasks, paired with native logout during cleanup; no client handshake is supplied. "
            + "No client login, packet transport, victory or reward is claimed.";
    private static final int MAX_START_TICKS = 600;
    private static final int MAX_BOSS_READY_TICKS = 200;
    private static final ResourceLocation CHANNEL_PROBE = ResourceLocation.fromNamespaceAndPath("raidkeeper_tests", "no_transport");
    private static final TicketType<UUID> BATTLE_TICKING = TicketType.create("raidkeeper_tests_native_battle", UUID::compareTo);
    // MC 1.21.1: FULL(33) - 3 = level 30 at the center, level 31 in its adjacent
    // chunks. This gives a 3x3 entity-ticking core for a native send-out near an edge.
    private static final int BATTLE_TICKET_DISTANCE = 3;

    private final FakePlayer player;
    private final MinecraftServer server;
    private final ServerGamePacketListenerImpl originalConnection;
    private final List<ServerPlayer> players;
    private final Map<UUID, ServerPlayer> playersByUuid;
    private final UUID tickingTicketId = UUID.randomUUID();
    private ServerLevel tickingLevel;
    private ChunkPos tickingCentre;
    private boolean ownsUuidEntry;
    private boolean ownsListEntry;
    private Runnable opacLogout;
    private boolean begun;
    private boolean done;
    private boolean closed;
    private boolean challengeAttempted;
    private PlayerPartyStore originalParty;
    private Pokemon ownedPokemon;
    private PokemonBattle battle;
    private RaidSession session;
    private int waitedTicks;
    private int bossReadyTicks;

    private NativeRaidBattleFixture(FakePlayer player) {
        this.player = player;
        this.server = player.server;
        this.originalConnection = player.connection;
        PlayerListAccessor access = (PlayerListAccessor) server.getPlayerList();
        this.players = access.raidkeeperTests$players();
        this.playersByUuid = access.raidkeeperTests$playersByUuid();
    }

    /** Call before hosting. Cobblemon resolves player actors through the native UUID map. */
    public static NativeRaidBattleFixture register(FakePlayer player) {
        NativeRaidBattleFixture fixture = new NativeRaidBattleFixture(player);
        fixture.requireServerThread();
        fixture.requireDisconnectedFixture();
        require(!fixture.playersByUuid.containsKey(player.getUUID())
                        && fixture.players.stream().noneMatch(existing -> existing.getUUID().equals(player.getUUID())),
                "The battle fixture refuses to replace an existing player registration");
        try {
            fixture.playersByUuid.put(player.getUUID(), player);
            fixture.ownsUuidEntry = true;
            // NeoForge exposes getPlayers() as an unmodifiable view of this backing list.
            fixture.players.add(player);
            fixture.ownsListEntry = true;
            require(fixture.server.getPlayerList().getPlayer(player.getUUID()) == player
                            && fixture.server.getPlayerList().getPlayers().contains(player),
                    "Native player UUID lookup or public player view does not resolve the battle fixture");
            if (ModList.get().isLoaded("openpartiesandclaims")) {
                fixture.opacLogout = OpacPlayerLifecycleFixture.initialize(player);
            }
            return fixture;
        } catch (RuntimeException | Error failure) {
            try { fixture.unregisterPlayer(); }
            catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    /** Challenges the already-hosted real boss, then polls native initialization on server ticks. */
    public void begin(GameTestHelper helper, RaidSession session, Runnable onStarted, Consumer<Throwable> onFailure) {
        requireServerThread();
        require(!begun && !closed, "The native battle fixture can only begin once");
        begun = true;
        this.session = session;
        awaitNativeBossState(helper, onStarted, onFailure);
    }

    private void awaitNativeBossState(GameTestHelper helper, Runnable onStarted, Consumer<Throwable> onFailure) {
        if (done || closed) return;
        try {
            require(server.getPlayerList().getPlayer(player.getUUID()) == player,
                    "The fixture player was unregistered before the native challenge");
            requireDisconnectedFixture();
            RaidInstance active = session.getActive();
            require(active != null && active.getBattles().isEmpty(), "Expected a fresh native raid instance");
            require(BattleRegistry.getBattleByParticipatingPlayer(player) == null,
                    "The fixture player was already participating in a battle");
            require(!RaidStoreFactory.hasPlayerParty(player.getUUID()), "The fixture already has a raid party override");

            PokemonEntity boss = active.getBossEntity();
            require(boss != null && boss.level() == player.level() && !boss.isRemoved()
                            && player.serverLevel().getEntity(boss.getId()) == boss,
                    "The real registered boss and player must share the raid dimension");
            require(boss.isAlive(), "The real raid boss died before the native challenge");
            require(player.serverLevel().players().contains(player),
                    "The native teleport did not register the host in the raid level's player list");
            require(server.tickRateManager().runsNormally(), "The native server entity tick loop is paused");
            ensureEntityTickingTicket(boss);
            // Raid Dens registers a freshly constructed entity before Cobblemon's
            // PokemonServerDelegate.tick establishes its SentOutState. The normal
            // battle actor resolves its world/position through Pokemon.entity, so
            // challenging before that native tick would create an unresolved actor.
            // Wait for the real tick; never assign the state or bypass flee checks.
            if (!tickingLevel.isPositionEntityTicking(boss.blockPosition())
                    || boss.tickCount == 0 || boss.getPokemon().getEntity() != boss) {
                require(++bossReadyTicks <= MAX_BOSS_READY_TICKS,
                        "Native boss activation timed out: entityTicks=" + boss.tickCount
                                + ", pokemonState=" + boss.getPokemon().getState().getClass().getSimpleName()
                                + ", pokemonResolvesBoss=" + (boss.getPokemon().getEntity() == boss)
                                + ", entityTicking=" + tickingLevel.isPositionEntityTicking(boss.blockPosition())
                                + ", ticketCentre=" + tickingCentre);
                helper.runAfterDelay(1, () -> awaitNativeBossState(helper, onStarted, onFailure));
                return;
            }

            originalParty = PlayerExtensionsKt.party(player);
            require(originalParty.isEmpty(), "Expected an empty disposable player party; existing Pokemon are left untouched");
            ownedPokemon = PokemonProperties.Companion.parse("pikachu level=50 moves=thunderbolt shiny=false").create(player);
            ownedPokemon.heal();
            require(!RaidUtils.isPokemonBlacklisted(ownedPokemon)
                            && !RaidUtils.isAbilityBlacklisted(ownedPokemon.getAbility())
                            && !RaidUtils.isHeldItemBlacklisted(ownedPokemon.heldItem()),
                    "The native raid rules reject the fixture Pokemon");
            require(originalParty.add(ownedPokemon) && originalParty.get(ownedPokemon.getUuid()) == ownedPokemon,
                    "The fixture Pokemon was not added to the native player party");

            player.setPos(boss.getX(), boss.getY(), boss.getZ() + 3.0);
            player.lookAt(EntityAnchorArgument.Anchor.EYES, boss.getBoundingBox().getCenter());
            require(PlayerExtensionsKt.canInteractWith(player, boss, Cobblemon.config.getBattleWildMaxDistance() * 4.0F),
                    "The normal eye-ray validation did not hit the real raid boss");
            require(boss.canBattle(player), "The native boss rejected battle eligibility before the challenge");

            challengeAttempted = true;
            new RaidChallengePacket(boss.getId(), ownedPokemon.getUuid(), session.boss().getBattleFormat().format())
                    .handleServer(player);
            battle = BattleRegistry.getBattleByParticipatingPlayer(player);
            require(battle != null, "The native challenge did not register a Cobblemon battle");
            validateRegistration();
            poll(helper, onStarted, onFailure);
        } catch (Throwable failure) {
            fail(onFailure, failure);
        }
    }

    private PlayerBattleActor validateRegistration() {
        require(server.getPlayerList().getPlayer(player.getUUID()) == player,
                "Native player lookup was lost during battle initialization");
        require(player.connection == originalConnection, "The native FakePlayer packet handler changed");
        require(BattleRegistry.getBattle(battle.getBattleId()) == battle
                        && BattleRegistry.getBattleByParticipatingPlayer(player) == battle,
                "Native BattleRegistry no longer contains the same player battle");
        RaidInstance active = session.getActive();
        require(active != null && active.getBattles().contains(battle),
                "RaidInstance does not contain the same native battle");
        require(((IRaidBattle) battle).crd_getRaidSession() == session
                        && active.getRaidState() == RaidState.IN_PROGRESS,
                "The native battle is not attached to its in-progress raid session");
        require(battle.getActor(player) instanceof PlayerBattleActor, "The native challenge did not create a player actor");
        PlayerBattleActor actor = (PlayerBattleActor) battle.getActor(player);
        require(actor.getEntity() == player && battle.getPlayers().contains(player),
                "The native player actor is unresolved or absent from the battle's player snapshot");
        require(!battle.getEnded(), "The native battle ended before initialization completed");
        return actor;
    }

    private void poll(GameTestHelper helper, Runnable onStarted, Consumer<Throwable> onFailure) {
        if (done || closed) return;
        try {
            PlayerBattleActor actor = validateRegistration();
            boolean sentOut = actor.getActivePokemon().stream().anyMatch(slot ->
                    slot.getBattlePokemon() != null && slot.getBattlePokemon().getEntity() != null);
            if (battle.getStarted() && (battle.getTurn() > 0 || actor.getRequest() != null) && sentOut) {
                done = true;
                try { onStarted.run(); }
                catch (Throwable failure) { onFailure.accept(failure); }
                return;
            }
            require(++waitedTicks <= MAX_START_TICKS, "Native Showdown initialization timed out: started="
                    + battle.getStarted() + ", turn=" + battle.getTurn() + ", request=" + (actor.getRequest() != null)
                    + ", sentOut=" + sentOut);
            helper.runAfterDelay(1, () -> poll(helper, onStarted, onFailure));
        } catch (Throwable failure) {
            fail(onFailure, failure);
        }
    }

    private void fail(Consumer<Throwable> onFailure, Throwable failure) {
        // A caller's GameTest failure can pass through both poll() and begin().
        // Never swallow that assertion merely because completion/cleanup already ran.
        if (done || closed) {
            if (failure instanceof RuntimeException runtime) throw runtime;
            if (failure instanceof Error error) throw error;
            throw new IllegalStateException("Native battle fixture callback failed", failure);
        }
        done = true;
        onFailure.accept(failure);
    }

    /** Call after native raid cancellation, including on failure. Only fixture-owned state is removed. */
    @Override
    public void close() {
        if (closed) return;
        requireServerThread();
        closed = true;
        done = true;
        List<Throwable> failures = new ArrayList<>();
        cleanupStep(failures, () -> {
            PokemonBattle ownedBattle = battle != null ? battle
                    : challengeAttempted ? BattleRegistry.getBattleByParticipatingPlayer(player) : null;
            if (ownedBattle != null && !ownedBattle.getEnded()) ownedBattle.stop();
            if (ownedBattle != null) require(BattleRegistry.getBattle(ownedBattle.getBattleId()) == null,
                    "The fixture's native battle remained registered after cancellation");
        });
        cleanupStep(failures, () -> {
            if (challengeAttempted && RaidStoreFactory.hasPlayerParty(player.getUUID())) {
                RaidStoreFactory.removePlayerParty(player);
            }
        });
        cleanupStep(failures, () -> {
            if (ownedPokemon != null) ownedPokemon.recall();
            if (ownedPokemon != null && originalParty != null && originalParty.get(ownedPokemon.getUuid()) == ownedPokemon) {
                require(originalParty.remove(ownedPokemon), "Could not remove the fixture-owned Pokemon from its original party");
            }
        });
        cleanupStep(failures, this::removeEntityTickingTicket);
        cleanupStep(failures, this::unregisterPlayer);
        if (!failures.isEmpty()) {
            IllegalStateException failure = new IllegalStateException("Native battle fixture cleanup failed", failures.getFirst());
            failures.stream().skip(1).forEach(failure::addSuppressed);
            throw failure;
        }
    }

    private void unregisterPlayer() {
        Runnable logout = opacLogout;
        opacLogout = null;
        try {
            if (logout != null) logout.run();
        } finally {
            if (ownsUuidEntry) playersByUuid.remove(player.getUUID(), player);
            if (ownsListEntry) players.remove(player);
            ownsUuidEntry = false;
            ownsListEntry = false;
        }
    }

    private void ensureEntityTickingTicket(PokemonEntity boss) {
        if (tickingLevel != null) return;
        tickingLevel = player.serverLevel();
        tickingCentre = new ChunkPos(boss.blockPosition());
        // Record ownership before the native call so failure cleanup can remove a
        // partially added ticket. The unique type and UUID cannot remove raid tickets.
        tickingLevel.getChunkSource().addRegionTicket(BATTLE_TICKING, tickingCentre,
                BATTLE_TICKET_DISTANCE, tickingTicketId);
    }

    private void removeEntityTickingTicket() {
        if (tickingLevel == null) return;
        tickingLevel.getChunkSource().removeRegionTicket(BATTLE_TICKING, tickingCentre,
                BATTLE_TICKET_DISTANCE, tickingTicketId);
        tickingLevel = null;
        tickingCentre = null;
    }

    private void requireServerThread() {
        require(server.isSameThread(), "Native battle fixture must run on the server thread");
    }

    private void requireDisconnectedFixture() {
        require(player.connection == originalConnection && !player.hasDisconnected(),
                "The fixture must retain its native FakePlayer packet handler");
        require(originalConnection.getConnection().channel() == null,
                "The server-only fixture must not create a client transport channel");
        require(!originalConnection.hasChannel(CHANNEL_PROBE),
                "A disconnected FakePlayer must not advertise negotiated payload channels");
    }

    private static void cleanupStep(List<Throwable> failures, Runnable action) {
        try { action.run(); }
        catch (Throwable failure) { failures.add(failure); }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
