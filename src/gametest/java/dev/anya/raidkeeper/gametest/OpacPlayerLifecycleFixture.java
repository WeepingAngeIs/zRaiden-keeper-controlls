package dev.anya.raidkeeper.gametest;

import dev.anya.raidkeeper.server.KeeperService;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xaero.pac.OpenPartiesAndClaims;
import xaero.pac.common.server.ServerData;
import xaero.pac.common.server.player.data.ServerPlayerData;
import xaero.pac.common.server.player.data.api.ServerPlayerDataAPI;

/** Native OPAC server lifecycle for a registered, disconnected raid-fixture player. */
public final class OpacPlayerLifecycleFixture {
    private static final Logger LOG = LoggerFactory.getLogger("raidkeeper-tests");

    private OpacPlayerLifecycleFixture() {}

    /** Call after registering the owned player and before yielding to any server tick. */
    public static Runnable initialize(FakePlayer player) {
        require(player.server.isSameThread(), "OPAC fixture login must run on the server thread");
        require(player.server.getPlayerList().getPlayer(player.getUUID()) == player
                        && player.server.getPlayerList().getPlayers().contains(player),
                "OPAC fixture login requires the same owned player in both native registrations");
        requireDisconnected(player);
        var serverData = ServerData.from(player.server);
        require(serverData != null, "Native OPAC server data is unavailable");
        ServerPlayerData data = (ServerPlayerData) ServerPlayerDataAPI.from(player);
        require(!data.hasHandledLogin(), "OPAC fixture refuses to initialize an already logged-in player twice");
        requireOrdinaryPermissions(player, data);
        require(!data.hasMod(), "The disconnected OPAC fixture must not claim a client handshake");
        boolean originalNonallyMode = data.isClaimsNonallyMode();
        NativeLogout logout = new NativeLogout(player, data);

        // Exact OPAC 0.33.0 ServerPlayerDataAPI.from sequence. Its ordinary gate
        // skips FakePlayers whose null channel makes Connection.isConnecting true.
        // This fixture intentionally registered that player for native raid actors,
        // so initialize the real tasks before OPAC iterates the server player list.
        data.setHandledLogin(true);
        try {
            serverData.getPlayerLoginHandler().handlePreWorldJoin(player, serverData);
            serverData.getPlayerWorldJoinHandler().onWorldJoin(serverData, player.serverLevel(), player);
            serverData.getPlayerLoginHandler().handlePostWorldJoin(player, serverData);
            require(data.getFullPartyPlayerSync() != null, "Native OPAC party synchronization task was not initialized");
            require(data.getClaimActionRequestHandler() != null, "Native OPAC claim action task was not initialized");
            require(data.getConfigSyncSpreadoutTask() != null, "Native OPAC config synchronization task was not initialized");
            require(data.getClaimsManagerPlayerClaimOwnerPropertiesSync() != null,
                    "Native OPAC claim-owner synchronization task was not initialized");
            require(data.getClaimsManagerPlayerSubClaimPropertiesSync() != null,
                    "Native OPAC subclaim synchronization task was not initialized");
            require(data.getClaimsManagerPlayerAnchorsSync() != null,
                    "Native OPAC claim-anchor synchronization task was not initialized");
            require(data.getClaimsManagerPlayerStateSync() != null,
                    "Native OPAC claim-state synchronization task was not initialized");
            require(data.getClaimsManagerPlayerRegionSync() != null,
                    "Native OPAC claim-region synchronization task was not initialized");
            require(data.getPartyMemberDynamicInfo() != null, "Native OPAC dynamic party information was not initialized");
            require(data.hasHandledLogin() && !data.hasMod(), "OPAC fixture login changed its no-handshake scope");
            require(data.isClaimsNonallyMode() == originalNonallyMode, "OPAC fixture changed the existing non-ally policy");
            requireOrdinaryPermissions(player, data);
            requireDisconnected(player);
            LOG.info("RAIDKEEPER_GAMETEST_OPAC_PLAYER_INITIALIZED: native pre/world/post login handlers "
                    + "created all eight scheduler tasks for the owned FakePlayer; no client channel, "
                    + "handshake or admin permission was supplied. OPAC server ticks remain unmodified.");
            return logout;
        } catch (RuntimeException | Error failure) {
            try { logout.run(); }
            catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    private static void requireDisconnected(FakePlayer player) {
        require(player.connection != null && player.connection.getConnection().channel() == null,
                "OPAC fixture must keep the native FakePlayer's disconnected transport");
        require(!player.connection.hasChannel(OpenPartiesAndClaims.MAIN_CHANNEL_LOCATION),
                "OPAC fixture must not advertise a negotiated client channel");
    }

    private static void requireOrdinaryPermissions(FakePlayer player, ServerPlayerData data) {
        require(!KeeperService.authorized(player) && !data.isClaimsAdminMode()
                        && !data.isClaimsModeratorMode() && !data.isPartiesAdminMode(),
                "The OPAC raid fixture must retain ordinary non-admin permissions");
    }

    /** Logout must run while the player is still registered; the caller unregisters in finally. */
    private static final class NativeLogout implements Runnable {
        private final FakePlayer player;
        private final ServerPlayerData data;
        private boolean closed;

        private NativeLogout(FakePlayer player, ServerPlayerData data) {
            this.player = player;
            this.data = data;
        }

        @Override
        public void run() {
            if (closed) return;
            closed = true;
            try {
                require(player.server.isSameThread(), "OPAC fixture logout must run on the server thread");
                require(player.server.getPlayerList().getPlayer(player.getUUID()) == player
                                && player.server.getPlayerList().getPlayers().contains(player),
                        "OPAC native logout must precede owned player unregistration");
                var serverData = ServerData.from(player.server);
                require(serverData != null, "Native OPAC server data disappeared before fixture logout");
                serverData.getPlayerLogoutHandler().handle(player, serverData);
                LOG.info("RAIDKEEPER_GAMETEST_OPAC_PLAYER_LOGGED_OUT: native logout ran before "
                        + "removal of the fixture-owned player registrations.");
            } finally {
                // Restore this fixture-owned lifecycle marker after native logout.
                // Native task implementations and their tick handlers are untouched.
                data.setHandledLogin(false);
            }
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
