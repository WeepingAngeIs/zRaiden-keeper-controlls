package dev.anya.raidkeeper.adventureserver;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.necro.raid.dens.common.CobblemonRaidDens;
import com.necro.raid.dens.common.blocks.ModBlocks;
import com.necro.raid.dens.common.blocks.block.RaidCrystalBlock;
import com.necro.raid.dens.common.blocks.entity.RaidCrystalBlockEntity;
import com.necro.raid.dens.common.data.raid.RaidBoss;
import com.necro.raid.dens.common.raids.helpers.RaidHelper;
import dev.anya.raidkeeper.adventure.AdventureEvidence;
import dev.anya.raidkeeper.verification.PackagedRuntimeProbe;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.Set;
import java.util.UUID;

/** The same native observer runs in the no-Keeper baseline and packaged-Keeper server.
 * Test commands only seed, record or terminate this owned disposable fixture.
 * Tested native /crd commands are submitted by the real client's ChatScreen.
 */
public final class AdventureServer {
    public static final BlockPos DEN = new BlockPos(8, 200, 8);
    public static final String MAGIKARP = "cobblemonraiddens:magikarp", AERODACTYL = "cobblemonraiddens:aerodactyl";
    private static final Set<String> MANUAL = Set.of("created", "replaced", "restored", "reset_manual", "respawn_timer", "denied_replace", "denied_reset");
    private static final JsonObject MARKS = new JsonObject();
    private static final JsonArray CHECKS = new JsonArray();
    private static MinecraftServer server;
    private static JsonObject identity;
    private static UUID originalDen;
    private static CompoundTag deniedTag;
    private static int generated, timerStart;
    private static long tick, resetStart;
    private static boolean prepared, finished, failed;

    private AdventureServer() {}
    @SubscribeEvent public static void started(ServerStartedEvent event) {
        try {
            AdventureEvidence.requireHosted(); server = event.getServer();
            require(server instanceof DedicatedServer, "Only a disposable dedicated server is allowed");
            identity = AdventureEvidence.upstreamIdentity();
            require(ModList.get().isLoaded("raidkeeper") == AdventureEvidence.candidate(), "Wrong server product presence");
            if (AdventureEvidence.candidate()) {
                identity = PackagedRuntimeProbe.capture("adventure-server");
                require(AdventureEvidence.PRODUCT_SHA.equals(identity.getAsJsonObject("packaged_jar").get("sha256").getAsString()), "Wrong product archive");
                identity.add("exact_upstream", AdventureEvidence.upstreamIdentity());
            } else {
                require(AdventureServer.class.getClassLoader().getResource("dev/anya/raidkeeper/RaidKeeper.class") == null, "Product class leaked into baseline");
                identity.addProperty("keeper_absent", true);
            }
            require(!CobblemonRaidDens.CONFIG.enable_spawning && CobblemonRaidDens.CONFIG.can_break == AdventureEvidence.removalReconnectPath()
                    && CobblemonRaidDens.CONFIG.reset_time == 3 && "GAME_TIME".equals(CobblemonRaidDens.CONFIG.reset_mode.name()), "Wrong explicit disposable controls");
            pass("exact_runtime", "Exact upstream archives and deployed Java; Keeper physically absent on baseline server or exact hash-pinned packaged candidate on candidate server.");
            publish();
        } catch (Throwable failure) { fail(failure); }
    }
    @SubscribeEvent public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("keeperadventure")
                .requires(source -> source.getEntity() instanceof ServerPlayer player && owned(player))
                .then(Commands.argument("action", StringArgumentType.greedyString()).executes(context -> execute(() -> {
                    ServerPlayer player = context.getSource().getPlayerOrException(); real(player);
                    String action = StringArgumentType.getString(context, "action");
                    if (action.equals("prepare")) prepare(player);
                    else if (action.startsWith("mark ")) mark(player, action.substring(5));
                    else if (action.equals("exhaust_manual")) exhaust(false);
                    else if (action.equals("exhaust_timer")) exhaust(true);
                    else if (action.equals("deop")) { server.getPlayerList().deop(player.getGameProfile()); deniedTag = tag(); }
                    else if (action.equals("adventure_operator")) { require(AdventureEvidence.candidate() && MARKS.keySet().equals(MANUAL), "Manual controls incomplete"); server.getPlayerList().op(player.getGameProfile()); }
                    else if (action.equals("raid_prepare")) { if (AdventureEvidence.occupiedUpdatePath()) AdventureOccupiedUpdate.prepare(player); else if (AdventureEvidence.manualSpawnPath()) AdventureManualSpawn.prepare(player); else if (AdventureEvidence.reconnectPath()) AdventureReconnect.prepare(player); else if (AdventureEvidence.defeatPath()) AdventureDefeat.prepare(player); else if (AdventureEvidence.exitPath()) AdventureExit.prepare(player); else AdventureRaid.prepare(player); server.getPlayerList().deop(player.getGameProfile()); }
                    else if (action.equals("finish")) finish(player);
                    else throw new IllegalArgumentException("Unknown owned fixture action");
                    publish();
                }))));
    }
    private static int execute(Checked task) {
        try { require(!finished && !failed, "Fixture already finished"); task.run(); return 1; }
        catch (Throwable failure) { fail(failure); return 0; }
    }
    private static boolean owned(ServerPlayer player) {
        return Boolean.getBoolean("raidkeeper.adventure.enabled") && "true".equals(System.getenv("GITHUB_ACTIONS"))
                && AdventureEvidence.PLAYER.equals(player.getGameProfile().getName());
    }
    public static void real(ServerPlayer player) {
        require(owned(player) && !(player instanceof FakePlayer) && player.server.isSameThread(), "Expected the owned real player on the server thread");
        require(player.connection != null && player.connection.getConnection().isConnected()
                && player.connection.getConnection().channel() != null, "No actual network connection");
        for (String channel : new String[]{"open", "update", "snapshot"}) require(!player.connection.hasChannel(ResourceLocation.parse("raidkeeper:" + channel)), "Keeper client channel present");
    }
    private static void prepare(ServerPlayer player) {
        require(!prepared && player.hasPermissions(2), "Prepare once through the real OP2 connection");
        var level = server.overworld();
        for (int x = 0; x <= 16; x++) for (int z = 0; z <= 16; z++) {
            for (int y = 199; y <= 205; y++) require(level.isEmptyBlock(new BlockPos(x, y, z)), "Fixture platform is not fresh");
            level.setBlock(new BlockPos(x, 199, z), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
        }
        player.setGameMode(GameType.SURVIVAL);
        player.teleportTo(level, 8.5, 200, 11.5, Set.of(), 180F, 20F);
        prepared = true;
        if (AdventureEvidence.occupiedUpdatePath()) AdventureOccupiedUpdate.seed(player);
        if (AdventureEvidence.removalReconnectPath()) AdventureRemoval.seed(player);
        pass("real_no_addon_connection", "Actual dedicated Survival connection; no Keeper payload channels, no FakePlayer or integrated server.");
    }
    private static void exhaust(boolean timer) {
        require(prepared && originalDen != null && RaidHelper.ACTIVE_RAIDS.isEmpty(), "Only an idle disposable den may be preconditioned");
        RaidCrystalBlockEntity den = crystal(); RaidBoss boss = den.getRaidBoss();
        require(boss != null && MAGIKARP.equals(boss.getId().toString()), "Expected the native ordinary boss for reset preconditions");
        // Explicit setup of an exhausted den. No asserted reset/respawn is forced.
        den.setRaidBoss(boss.getId(), server.overworld().getGameTime());
        den.setClears(boss.getMaxClears());
        server.overworld().setBlock(DEN, den.getBlockState().setValue(RaidCrystalBlock.ACTIVE, false).setValue(RaidCrystalBlock.CAN_RESET, timer), 3);
        den.setChanged();
        resetStart = server.overworld().getGameTime(); timerStart = generated; deniedTag = tag();
    }
    private static void mark(ServerPlayer player, String name) {
        require(MANUAL.contains(name) && !MARKS.has(name), "Repeated or unknown manual observation");
        RaidCrystalBlockEntity den = crystal(); var state = den.getBlockState();
        String boss = den.getRaidBossLocation() == null ? "" : den.getRaidBossLocation().toString();
        if (name.equals("created")) {
            require(MARKS.isEmpty() && MAGIKARP.equals(boss) && den.getClears() == 0 && state.getValue(RaidCrystalBlock.ACTIVE), "Native create did not materialize the ordinary den"); originalDen = den.getUuid();
        } else require(originalDen.equals(den.getUuid()), "Native command replaced the block entity identity");
        switch (name) {
            case "replaced" -> require(AERODACTYL.equals(boss) && state.getValue(RaidCrystalBlock.IS_ADVENTURE) && den.getClears() == 0, "Native replacement did not select the embedded adventure");
            case "restored" -> require(MAGIKARP.equals(boss) && !state.getValue(RaidCrystalBlock.IS_ADVENTURE) && den.getClears() == 0, "Native replacement did not restore an ordinary den");
            case "reset_manual" -> require(MAGIKARP.equals(boss) && den.getClears() == 0 && state.getValue(RaidCrystalBlock.ACTIVE) && !state.getValue(RaidCrystalBlock.CAN_RESET), "Native resetclears failed");
            case "respawn_timer" -> {
                require(den.getClears() == 0 && state.getValue(RaidCrystalBlock.ACTIVE) && MAGIKARP.equals(boss)
                        && generated == timerStart + 1 && tag().getCompound("reset_context").getLong("game_time") > resetStart,
                        "Native timer did not regenerate exactly once");
                server.overworld().setBlock(DEN, state.setValue(RaidCrystalBlock.CAN_RESET, false), 3);
            }
            case "denied_replace", "denied_reset" -> require(!player.hasPermissions(2) && tag().equals(deniedTag), "Ordinary-player negative control changed native den NBT");
            default -> { }
        }
        require(!CobblemonRaidDens.CONFIG.enable_spawning && !CobblemonRaidDens.CONFIG.can_break, "Native commands must not alter generation/protection settings");
        require(RaidHelper.ACTIVE_RAIDS.isEmpty(), "Manual controls unexpectedly started a raid");
        int count = 0;
        for (int x=0;x<=16;x++) for(int z=0;z<=16;z++) if(server.overworld().getBlockState(new BlockPos(x,200,z)).is(ModBlocks.RAID_CRYSTAL_BLOCK.value())) count++;
        require(count == 1, "Manual creation or reset duplicated a den");
        JsonObject result = denState();
        result.addProperty("uuid_preserved", originalDen.equals(den.getUuid())); result.addProperty("den_count", count);
        result.addProperty("operator", player.hasPermissions(2)); result.addProperty("generation_disabled", true); result.addProperty("ordinary_breaking_disabled", true);
        // These stable fields are compared across separate native and Keeper servers.
        JsonObject parity = result.deepCopy(); parity.remove("uuid"); parity.remove("nbt"); parity.remove("native_assignments");
        MARKS.add(name, parity);
        pass("native_"+name, "Actual client /crd entry and independent server state: " + parity);
    }
    public static void generated(BlockPos position) { if (prepared && DEN.equals(position)) generated++; }
    public static RaidCrystalBlockEntity crystal() {
        require(server.overworld().getBlockEntity(DEN) instanceof RaidCrystalBlockEntity, "Native crystal absent");
        return (RaidCrystalBlockEntity) server.overworld().getBlockEntity(DEN);
    }
    private static CompoundTag tag() { return crystal().saveWithoutMetadata(server.registryAccess()); }
    private static JsonObject denState() {
        JsonObject result = new JsonObject();
        if (server == null || !(server.overworld().getBlockEntity(DEN) instanceof RaidCrystalBlockEntity den)) { result.addProperty("present", false); return result; }
        var state = den.getBlockState();
        result.addProperty("present", true); result.addProperty("uuid", den.getUuid().toString());
        result.addProperty("boss", den.getRaidBossLocation() == null ? "" : den.getRaidBossLocation().toString());
        result.addProperty("active", state.getValue(RaidCrystalBlock.ACTIVE)); result.addProperty("adventure", state.getValue(RaidCrystalBlock.IS_ADVENTURE));
        result.addProperty("can_reset", state.getValue(RaidCrystalBlock.CAN_RESET)); result.addProperty("cycle_mode", state.getValue(RaidCrystalBlock.CYCLE_MODE).name());
        result.addProperty("tier", state.getValue(RaidCrystalBlock.RAID_TIER).name()); result.addProperty("type", state.getValue(RaidCrystalBlock.RAID_TYPE).name());
        result.addProperty("clears", den.getClears()); result.addProperty("native_assignments", generated); result.addProperty("nbt", tag().toString());
        return result;
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        if(server == null || finished || failed) return;
        try { tick++; observeRaid(player()); if(tick % 2 == 0) publish(); }
        catch(Throwable failure) { fail(failure); }
    }
    private static ServerPlayer player() {
        ServerPlayer player = server == null ? null : server.getPlayerList().getPlayerByName(AdventureEvidence.PLAYER);
        return (AdventureEvidence.reconnectPath() || AdventureEvidence.removalReconnectPath()) && player != null && !player.connection.getConnection().isConnected() ? null : player;
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST) public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (AdventureEvidence.removalReconnectPath() && !finished && !failed && event.getEntity() instanceof ServerPlayer player)
            try { AdventureRemoval.logout(player); } catch (Throwable failure) { fail(failure); }
        if (AdventureEvidence.reconnectPath() && !finished && !failed && event.getEntity() instanceof ServerPlayer player)
            try { AdventureReconnect.logout(player); } catch (Throwable failure) { fail(failure); }
    }
    @SubscribeEvent(priority = EventPriority.LOWEST) public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (AdventureEvidence.removalReconnectPath() && !finished && !failed && event.getEntity() instanceof ServerPlayer player)
            try { AdventureRemoval.login(player); } catch (Throwable failure) { fail(failure); }
        if (AdventureEvidence.reconnectPath() && !finished && !failed && event.getEntity() instanceof ServerPlayer player)
            try { AdventureReconnect.login(player); } catch (Throwable failure) { fail(failure); }
    }
    private static JsonObject state() {
        JsonObject result = AdventureEvidence.provenance("Native manual controls parity and no-addon fossil adventure; live preset is not an input.");
        result.addProperty("tick", tick); result.addProperty("prepared", prepared);
        JsonObject srv = new JsonObject(); srv.addProperty("dedicated", server instanceof DedicatedServer); result.add("server", srv);
        ServerPlayer player = player(); JsonObject p = new JsonObject(); p.addProperty("present", player != null);
        if(player != null) { real(player); p.addProperty("operator", player.hasPermissions(2)); p.addProperty("dimension",player.level().dimension().location().toString()); p.addProperty("real_connection",true); p.addProperty("keeper_channels_absent",true); }
        result.add("player",p); result.add("den",denState()); result.add("marks",MARKS.deepCopy());
        result.add("raid", observeRaid(player));
        return result;
    }
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true) public static void broken(net.neoforged.neoforge.event.level.BlockEvent.BreakEvent event) {
        if (AdventureEvidence.removalReconnectPath() && !finished && !failed)
            try { AdventureRemoval.breakAttempt(event); } catch (Throwable failure) { fail(failure); }
    }
    private static JsonObject observeRaid(ServerPlayer player) { return AdventureEvidence.removalReconnectPath() ? AdventureRemoval.observe(player) : AdventureEvidence.occupiedUpdatePath() ? AdventureOccupiedUpdate.observe(player) : AdventureEvidence.manualSpawnPath() ? AdventureManualSpawn.observe(player) : AdventureEvidence.reconnectPath() ? AdventureReconnect.observe(player) : AdventureEvidence.defeatPath() ? AdventureDefeat.observe(player) : AdventureEvidence.exitPath() ? AdventureExit.observe(player) : AdventureRaid.observe(player); }
    private static void publish() throws Exception { AdventureEvidence.write("server-state.json", state()); }
    private static void finish(ServerPlayer player) throws Exception {
        require((AdventureEvidence.continuation() ? MARKS.isEmpty() : MARKS.keySet().equals(MANUAL)) && !player.hasPermissions(2), "Unexpected manual execution or ordinary permissions incomplete");
        if (AdventureEvidence.candidate()) require(AdventureEvidence.removalReconnectPath() ? AdventureRemoval.completed() : AdventureEvidence.occupiedUpdatePath() ? AdventureOccupiedUpdate.completed() : AdventureEvidence.manualSpawnPath() ? AdventureManualSpawn.completed() : AdventureEvidence.reconnectPath() ? AdventureReconnect.completed() : AdventureEvidence.defeatPath() ? AdventureDefeat.completed() : AdventureEvidence.exitPath() ? AdventureExit.completed() : AdventureRaid.completed(), "Scoped native scenario is incomplete");
        if (AdventureEvidence.removalReconnectPath()) pass("manual_den_removal_reconnect", "One ordinary Survival mining input removed the idle breakable den; zero den blocks/entities and unchanged 2022 neighbors before logout, while offline and after the same profile reconnected. Native removal only, no repair or replacement; 100 stable ticks in each phase.");
        if (AdventureEvidence.occupiedUpdatePath()) {
            pass("one_native_occupied_update", "One OP2 native existing-den branch changes the seeded Magikarp/CONFIG den to Aerodactyl/NONE, with native derived tier/type/adventure changes, the same block entity and UUID, one den and unchanged 2022 neighboring block/entity snapshots for at least 100 ticks.");
            pass("updated_den_native_usability", "The updated same-UUID den hosts one ordinary no-addon player and a genuine native first-room battle. No completed lifecycle suite is repeated.");
        }
        if (AdventureEvidence.manualSpawnPath()) {
            pass("one_native_operator_spawn", "Exactly one OP2 native /crd dens invocation at the chosen valid location; one crystal/block entity, one changed target and unchanged 2022 neighboring block/entity snapshots in the 17x17x7 volume, observed for at least 100 server ticks.");
            pass("spawned_den_native_usability", "The same den UUID hosted one ordinary no-addon player and a genuine native first-room battle. This narrow case ends at usability; completed lifecycle/reconnect evidence is reused.");
        }
        if (AdventureEvidence.reconnectPath()) pass("active_room_reconnect_cleanup", "One native Disconnect/reconnect with the same ordinary no-addon player during an active battle; independent offline observations and 100 clean post-reconnect ticks, original home/party, no reward, stale session, battle, region or tracked room Pokemon. No post-start fixture mutation.");
        if (AdventureEvidence.defeatPath()) pass("normal_defeat_return_and_reentry", "Native combat defeated the ordinary player's party in two distinct battles; post-defeat return retained the den and party with no rewards and 100 clean ticks each. A normal native healer interaction enabled same-den reentry; no forced outcomes or repair commands.");
        if (AdventureEvidence.exitPath()) pass("active_battle_exit_and_reentry", "Two actual ordinary-player Leave packets ended distinct native battles; both returns retained the original den and party, with no rewards and 100 consecutive clean server ticks. Same-den native reentry required no reset or repair.");
        JsonObject result = AdventureEvidence.provenance("Native command parity and, only on candidate server, genuine no-addon client adventure.");
        result.addProperty("passed", true); result.add("runtime_identity", identity); result.add("checks",CHECKS.deepCopy());
        result.add("manual_parity", MARKS.deepCopy()); result.add("final_state",state());
        AdventureEvidence.write("server-results.json", result); finished=true;
        System.out.println("RAIDKEEPER_ADVENTURE_SERVER_PASS "+AdventureEvidence.mode());
    }
    private static void pass(String name,String scope) { JsonObject result=new JsonObject();result.addProperty("check",name);result.addProperty("status","passed");result.addProperty("scope",scope);CHECKS.add(result);System.out.println("RAIDKEEPER_ADVENTURE_SERVER_CHECK "+name); }
    private static void fail(Throwable failure) { failed=true;failure.printStackTrace();try{JsonObject result=AdventureEvidence.provenance("Failure, not a completed pass");result.addProperty("passed",false);result.addProperty("error",failure.toString());result.add("runtime_identity",identity);result.add("checks",CHECKS);AdventureEvidence.write("server-results.json",result);}catch(Throwable secondary){secondary.printStackTrace();} }
    public static void require(boolean condition,String message){AdventureEvidence.require(condition,message);}
    @FunctionalInterface private interface Checked { void run() throws Exception; }
}
