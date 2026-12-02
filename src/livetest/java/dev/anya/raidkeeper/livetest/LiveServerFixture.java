package dev.anya.raidkeeper.livetest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.anya.raidkeeper.net.KeeperNetwork;
import dev.anya.raidkeeper.server.KeeperService;
import net.minecraft.commands.Commands;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.LinkedHashSet;
import java.util.Set;

/** Observations and explicitly scoped disposable setup, never production config setters. */
@EventBusSubscriber(modid = LiveTestMod.ID)
public final class LiveServerFixture {
    private static final JsonObject MARKS = new JsonObject();
    private static final JsonArray CHECKS = new JsonArray();
    private static final Set<String> RECORDED = new LinkedHashSet<>();
    private static JsonObject identity;
    private static MinecraftServer server;
    private static JsonObject beforeDeop;
    private static long tick;
    private static int allowedRequests;
    private static int deniedRequests;
    private static boolean raidPrepared;
    private static boolean finished;
    private static boolean failed;

    private LiveServerFixture() {}

    @SubscribeEvent
    public static void started(ServerStartedEvent event) {
        if (!"server".equals(System.getProperty("raidkeeper.livetest.role"))) return;
        try {
            LiveEvidence.requireHosted();
            server = event.getServer();
            LiveEvidence.require(server instanceof DedicatedServer, "A real dedicated server is required");
            identity = LiveEvidence.identity("live-server");
            pass("packaged_server_identity", "Native dedicated server loaded the original production JAR, exact target dependencies, deployed JVM and verified official Carry On archive.");
            publish();
        } catch (Throwable failure) { fail(failure); }
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        if (!"server".equals(System.getProperty("raidkeeper.livetest.role"))) return;
        event.getDispatcher().register(Commands.literal("keeperfixture")
                .requires(source -> source.getEntity() instanceof ServerPlayer player && owned(player))
                .then(Commands.literal("mark").then(Commands.argument("name", StringArgumentType.word())
                        .executes(context -> execute(() -> mark(context.getSource().getPlayerOrException(),
                                StringArgumentType.getString(context, "name"))))))
                .then(Commands.literal("deop").executes(context -> execute(() -> deop(context.getSource().getPlayerOrException()))))
                .then(Commands.literal("op").executes(context -> execute(() -> {
                    ServerPlayer player = context.getSource().getPlayerOrException();
                    player.server.getPlayerList().op(player.getGameProfile());
                    publish();
                })))
                .then(Commands.literal("raid_prepare").executes(context -> execute(() -> {
                    LiveEvidence.require(!raidPrepared, "The native raid fixture may only be prepared once");
                    ServerPlayer player = context.getSource().getPlayerOrException();
                    requireRealPlayer(player);
                    LiveEvidence.require(!player.hasPermissions(2), "The raid client must remain an ordinary player");
                    LiveRaidServer.prepare(player);
                    raidPrepared = true;
                    publish();
                })))
                .then(Commands.literal("finish").executes(context -> execute(LiveServerFixture::finish))));
    }

    private static int execute(CheckedAction action) {
        try {
            LiveEvidence.require(!failed && !finished, "Fixture is already complete or failed");
            action.run();
            return 1;
        } catch (Throwable failure) {
            fail(failure);
            return 0;
        }
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        if (server == null || event.getServer() != server || finished || failed) return;
        tick++;
        if (tick % 5 != 0) return;
        try { publish(); }
        catch (Throwable failure) { fail(failure); }
    }

    /** Passive RETURN observation of the production permission guard; no cancellation or changed return. */
    public static void permissionChecked(ServerPlayer player, boolean allowed) {
        if (server == null || !owned(player) || finished || failed) return;
        if (allowed) allowedRequests++;
        else deniedRequests++;
    }

    private static boolean owned(ServerPlayer player) {
        return Boolean.getBoolean("raidkeeper.livetest.enabled")
                && "true".equals(System.getenv("GITHUB_ACTIONS"))
                && LiveEvidence.PLAYER.equals(player.getGameProfile().getName());
    }

    private static void requireRealPlayer(ServerPlayer player) {
        LiveEvidence.require(owned(player) && !(player instanceof FakePlayer), "Expected only the owned real connected fixture player");
        LiveEvidence.require(player.connection != null && player.connection.getConnection().channel() != null
                        && player.connection.getConnection().isConnected(),
                "The player must have an actual connected network channel");
        LiveEvidence.require(player.connection.hasChannel(KeeperNetwork.SnapshotPayload.TYPE),
                "The real client did not negotiate the production settings payload channel");
    }

    private static JsonObject controls() throws Exception {
        JsonObject result = new JsonObject();
        result.addProperty("revision", KeeperService.revision());
        result.add("stored", KeeperService.storedValues().toJson());
        result.add("effective", KeeperService.values().toJson());
        result.addProperty("file_sha256", LiveEvidence.sha256(KeeperService.configPath()));
        return result;
    }

    private static JsonObject playerState(ServerPlayer player) {
        JsonObject result = new JsonObject();
        result.addProperty("present", player != null);
        if (player == null) return result;
        result.addProperty("name", player.getGameProfile().getName());
        result.addProperty("op_level2", player.hasPermissions(2));
        result.addProperty("fake_player", player instanceof FakePlayer);
        result.addProperty("connected", player.connection.getConnection().isConnected());
        result.addProperty("real_channel", player.connection.getConnection().channel() != null);
        result.addProperty("settings_channel", player.connection.hasChannel(KeeperNetwork.SnapshotPayload.TYPE));
        result.addProperty("dimension", player.level().dimension().location().toString());
        result.addProperty("x", player.getX());
        result.addProperty("y", player.getY());
        result.addProperty("z", player.getZ());
        return result;
    }

    private static JsonObject snapshot(ServerPlayer player) throws Exception {
        JsonObject result = new JsonObject();
        result.addProperty("tick", tick);
        result.add("controls", controls());
        result.add("player", playerState(player));
        return result;
    }

    private static void mark(ServerPlayer player, String name) throws Exception {
        requireRealPlayer(player);
        LiveEvidence.require(name.matches("[a-z][a-z0-9_]{0,63}") && !MARKS.has(name), "Invalid or repeated fixture marker");
        JsonObject current = snapshot(player);
        MARKS.add(name, current);
        switch (name) {
            case "settings_initial" -> {
                LiveEvidence.require(player.hasPermissions(2), "Initial operator screen requires native OP level 2");
                pass("real_client_connection", "A real non-FakePlayer connection negotiated the product snapshot channel with the disposable dedicated server.");
            }
            case "settings_saved" -> {
                JsonObject initial = MARKS.getAsJsonObject("settings_initial").getAsJsonObject("controls");
                JsonObject before = initial.getAsJsonObject("stored");
                JsonObject after = current.getAsJsonObject("controls").getAsJsonObject("stored");
                LiveEvidence.require(before.get("enableSpawning").getAsBoolean() != after.get("enableSpawning").getAsBoolean()
                                && !after.get("canBreak").getAsBoolean(), "The observed client edit was not saved to native server controls");
                JsonObject oldRates = before.getAsJsonObject("spawnRates").deepCopy();
                JsonObject newRates = after.getAsJsonObject("spawnRates").deepCopy();
                int expected = oldRates.has("minecraft:the_end") && oldRates.get("minecraft:the_end").getAsInt() == 37 ? 41 : 37;
                LiveEvidence.require(newRates.has("minecraft:the_end") && newRates.get("minecraft:the_end").getAsInt() == expected,
                        "The client End rate did not reach the native server file");
                oldRates.remove("minecraft:the_end");
                newRates.remove("minecraft:the_end");
                LiveEvidence.require(oldRates.equals(newRates) && before.get("tierWeights").equals(after.get("tierWeights")),
                        "Unedited dimension/tier rules changed during the client save");
                LiveEvidence.require(!initial.get("revision").equals(current.getAsJsonObject("controls").get("revision"))
                                && !initial.get("file_sha256").equals(current.getAsJsonObject("controls").get("file_sha256")),
                        "Client save did not change both native revision and on-disk bytes");
                pass("client_save_persisted", "Server independently observed the UI edits in native stored/effective controls and changed on-disk config/revision; unedited rates and tier maps were preserved.");
            }
            case "settings_reload" -> {
                LiveEvidence.require(MARKS.getAsJsonObject("settings_saved").get("controls").equals(current.get("controls")),
                        "Screen Reload changed saved server controls or file bytes");
                pass("screen_reload_preserved_server", "The production screen refresh returned the saved controls while the native server revision and file hash remained unchanged.");
            }
            case "settings_denied_save", "settings_denied_reload", "settings_denied_command" -> {
                LiveEvidence.require(beforeDeop != null && !player.hasPermissions(2)
                                && beforeDeop.equals(current.get("controls")),
                        "An ordinary-player attempt changed native server controls or retained OP permission");
                pass(name, "Native OP permission was removed; this real client attempt left native controls, revision and on-disk file bytes unchanged.");
            }
            default -> { /* Named snapshots are observations; only explicit checks above are passes. */ }
        }
        publish();
    }

    private static void deop(ServerPlayer player) throws Exception {
        requireRealPlayer(player);
        LiveEvidence.require(beforeDeop == null && player.hasPermissions(2), "Native de-op requires the original operator exactly once");
        beforeDeop = controls();
        server.getPlayerList().deop(player.getGameProfile());
        LiveEvidence.require(!player.hasPermissions(2), "Native operator-list revocation failed");
        publish();
    }

    private static void publish() throws Exception {
        ServerPlayer player = server.getPlayerList().getPlayerByName(LiveEvidence.PLAYER);
        JsonObject state = snapshot(player);
        JsonObject serverInfo = new JsonObject();
        serverInfo.addProperty("dedicated", server instanceof DedicatedServer);
        serverInfo.addProperty("tick", tick);
        serverInfo.addProperty("has_fake_players", server.getPlayerList().getPlayers().stream().anyMatch(FakePlayer.class::isInstance));
        state.add("server", serverInfo);
        state.addProperty("status", failed ? "failed" : finished ? "passed" : "running");
        state.addProperty("allowed_permission_checks", allowedRequests);
        state.addProperty("denied_permission_checks", deniedRequests);
        state.add("marks", MARKS.deepCopy());
        state.add("raid", raidPrepared && player != null ? LiveRaidServer.observe(player) : new JsonObject());
        LiveEvidence.write("server-state.json", state);
    }

    private static void finish() throws Exception {
        for (String name : new String[]{"settings_initial", "settings_saved", "settings_reload", "settings_before_deop",
                "settings_denied_save", "settings_denied_reload", "settings_denied_command"}) {
            LiveEvidence.require(MARKS.has(name), "Missing connected settings marker: " + name);
        }
        LiveEvidence.require(allowedRequests >= 2 && deniedRequests >= 2,
                "Production permission guard did not observe both allowed and denied real network requests");
        LiveEvidence.require(raidPrepared && LiveRaidServer.completed(), "Native connected raid lifecycle is incomplete");
        pass("production_permission_guard", "Passive observations of the unchanged product guard recorded authorized requests and at least two denied real-client requests after native de-op.");
        pass("native_connected_raid_complete", "The native raid observer established the connected ordinary player's hosting, battle, victory, reward/catch, pouch use, return and cleanup.");
        finished = true;
        publish();
        JsonObject result = report(true);
        result.add("final_state", LiveEvidence.read("server-state.json"));
        LiveEvidence.write("server-results.json", result);
        System.out.println("RAIDKEEPER_LIVE_SERVER_PASS");
    }

    private static void pass(String name, String scope) {
        if (!RECORDED.add(name)) return;
        JsonObject check = new JsonObject();
        check.addProperty("check", name);
        check.addProperty("status", "passed");
        check.addProperty("scope", scope);
        CHECKS.add(check);
        System.out.println("RAIDKEEPER_LIVE_SERVER_CHECK " + name + " " + scope);
    }

    private static JsonObject report(boolean passed) {
        JsonObject result = LiveEvidence.provenance("Real localhost dedicated server and connected client. Only disposable setup/observations use the fixture commands; production settings, native raid interactions and network handlers are unchanged.");
        result.addProperty("passed", passed);
        result.add("checks", CHECKS.deepCopy());
        result.add("marks", MARKS.deepCopy());
        result.add("runtime_identity", identity);
        result.addProperty("allowed_permission_checks", allowedRequests);
        result.addProperty("denied_permission_checks", deniedRequests);
        return result;
    }

    private static void fail(Throwable failure) {
        failed = true;
        failure.printStackTrace();
        try {
            JsonObject result = report(false);
            result.addProperty("error", failure.toString());
            LiveEvidence.write("server-results.json", result);
            if (server != null) publish();
        } catch (Throwable writeFailure) { writeFailure.printStackTrace(); }
    }

    @FunctionalInterface
    private interface CheckedAction { void run() throws Exception; }
}
