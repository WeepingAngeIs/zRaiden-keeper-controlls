package dev.anya.raidkeeper.coexistserver;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.necro.raid.dens.common.blocks.ModBlocks;
import com.necro.raid.dens.common.blocks.block.RaidCrystalBlock;
import dev.anya.raidkeeper.coexist.CoexistEvidence;
import dev.anya.raidkeeper.config.KeeperValues;
import dev.anya.raidkeeper.net.KeeperNetwork;
import dev.anya.raidkeeper.server.KeeperProtection;
import dev.anya.raidkeeper.server.KeeperService;
import dev.anya.raidkeeper.verification.PackagedRuntimeProbe;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import tschipp.carryon.common.carry.CarryOnDataManager;
import tschipp.carryon.common.carry.PickupHandler;

import java.util.Set;

/** Setup and passive server observations; all tested pickup/place actions come from the real client. */
@EventBusSubscriber(modid = CoexistServerMod.ID)
public final class CoexistServer {
    private static final BlockPos CHEST = new BlockPos(4, 200, 8);
    private static final BlockPos DEN = new BlockPos(8, 200, 8);
    private static final BlockPos ADVENTURE = new BlockPos(12, 200, 8);
    private static final BlockPos DESTINATION = new BlockPos(4, 200, 4);
    private static final AABB AREA = new AABB(0, 198, 0, 17, 205, 17);
    private static final Set<String> ACTION_NAMES = Set.of("protected_ordinary", "protected_operator", "unprotected_native", "adventure", "chest_open", "chest_pickup", "chest_place", "placed_open");
    private static final JsonArray CHECKS = new JsonArray();
    private static final JsonObject RESULTS = new JsonObject();
    private static final JsonObject MARKS = new JsonObject();
    private static MinecraftServer server;
    private static JsonObject identity;
    private static JsonObject initialControls;
    private static Action action;
    private static long tick;
    private static int keyDowns, keyUps;
    private static boolean prepared, failed, finished;

    private CoexistServer() {}

    @SubscribeEvent
    public static void started(ServerStartedEvent event) {
        try {
            CoexistEvidence.requireHosted();
            server = event.getServer();
            require(server instanceof DedicatedServer, "Only a real dedicated server is valid");
            identity = PackagedRuntimeProbe.capture("coexist-server");
            require(CoexistEvidence.PRODUCT_SHA.equals(identity.getAsJsonObject("packaged_jar").get("sha256").getAsString()), "Wrong reused product");
            JsonObject upstream = CoexistEvidence.upstreamIdentity();
            require(upstream.get("verified").getAsBoolean(), "Exact upstream identities failed");
            identity.add("coexist_upstream", upstream);
            require(!KeeperService.values().enableSpawning() && KeeperService.values().canBreak(), "Expected only explicit disposable startup controls");
            initialControls = controls();
            pass("exact_packaged_server", "The real dedicated server loaded the unchanged beta.2 archive and the exact verified dependencies and deployed JVM.");
            publish();
        } catch (Throwable failure) { fail(failure); }
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("keepercoexist")
                .requires(source -> source.getEntity() instanceof ServerPlayer player && owned(player))
                .then(Commands.literal("prepare").executes(context -> execute(() -> prepare(context.getSource().getPlayerOrException()))))
                .then(Commands.literal("deop").executes(context -> execute(() -> {
                    ServerPlayer player = context.getSource().getPlayerOrException(); real(player);
                    server.getPlayerList().deop(player.getGameProfile()); publish();
                })))
                .then(Commands.literal("mark").then(Commands.argument("name", StringArgumentType.word())
                        .executes(context -> execute(() -> mark(context.getSource().getPlayerOrException(), StringArgumentType.getString(context, "name"))))))
                .then(Commands.literal("arm").then(Commands.argument("name", StringArgumentType.word())
                        .executes(context -> execute(() -> arm(context.getSource().getPlayerOrException(), StringArgumentType.getString(context, "name"))))))
                .then(Commands.literal("verify").executes(context -> execute(() -> verify(context.getSource().getPlayerOrException()))))
                .then(Commands.literal("finish").executes(context -> execute(CoexistServer::finish))));
    }

    private static int execute(CheckedAction task) {
        try { require(!failed && !finished, "Fixture already completed"); task.run(); return 1; }
        catch (Throwable failure) { fail(failure); return 0; }
    }

    private static boolean owned(ServerPlayer player) {
        return Boolean.getBoolean("raidkeeper.coexist.enabled") && "true".equals(System.getenv("GITHUB_ACTIONS"))
                && CoexistEvidence.PLAYER.equals(player.getGameProfile().getName());
    }

    private static void real(ServerPlayer player) {
        require(owned(player) && !(player instanceof FakePlayer), "Expected only the synthetic owned real player");
        require(player.connection != null && player.connection.getConnection().isConnected()
                && player.connection.getConnection().channel() != null, "Missing real network connection");
        require(!player.connection.hasChannel(KeeperNetwork.SnapshotPayload.TYPE)
                && !player.connection.hasChannel(KeeperNetwork.OpenPayload.TYPE)
                && !player.connection.hasChannel(KeeperNetwork.UpdatePayload.TYPE), "Client unexpectedly negotiated Keeper payloads");
    }

    private static void prepare(ServerPlayer player) throws Exception {
        real(player);
        require(!prepared && player.hasPermissions(2), "Setup requires the original disposable OP2 connection once");
        var level = server.overworld();
        for (int x = 0; x <= 16; x++) for (int z = 0; z <= 16; z++) {
            for (int y = 199; y <= 204; y++) require(level.isEmptyBlock(new BlockPos(x, y, z)), "Fixture area must be fresh empty space");
            level.setBlock(new BlockPos(x, 199, z), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
        }
        BlockState crystal = ModBlocks.RAID_CRYSTAL_BLOCK.value().defaultBlockState()
                .setValue(RaidCrystalBlock.ACTIVE, false).setValue(RaidCrystalBlock.CAN_RESET, false)
                .setValue(RaidCrystalBlock.IS_NATURAL, false).setValue(RaidCrystalBlock.IS_ADVENTURE, false);
        require(level.setBlock(DEN, crystal, 3) && level.setBlock(ADVENTURE, crystal.setValue(RaidCrystalBlock.IS_ADVENTURE, true), 3), "Could not place disposable inactive native crystals");
        require(level.setBlock(CHEST, Blocks.CHEST.defaultBlockState(), 3), "Could not place positive chest control");
        ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(CHEST);
        ItemStack namedChest = new ItemStack(Items.CHEST);
        namedChest.set(DataComponents.CUSTOM_NAME, Component.literal("Carry fixture sentinel"));
        chest.applyComponentsFromItemStack(namedChest);
        chest.setItem(0, new ItemStack(Items.EMERALD, 13));
        chest.setItem(5, new ItemStack(Items.DIAMOND, 2));
        chest.setChanged();
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        player.getInventory().selected = 0;
        player.getFoodData().setFoodLevel(20);
        player.setHealth(player.getMaxHealth());
        player.teleportTo(level, DEN.getX() + 0.5, 200, DEN.getZ() + 2.0, Set.of(), 180, 35);
        level.setDayTime(6000);
        prepared = true;
        pass("no_addon_real_join", "A real survival client lacking all Keeper channels joined the Keeper server. No FakePlayer or integrated server was used.");
        publish();
    }

    private static void mark(ServerPlayer player, String name) throws Exception {
        real(player);
        require(Set.of("operator_command", "ordinary_command").contains(name) && !MARKS.has(name), "Unknown or repeated command marker");
        require(initialControls.equals(controls()), "A no-addon command changed server controls");
        require(player.hasPermissions(2) == name.equals("operator_command"), "Wrong command permission control");
        MARKS.add(name, snapshot(player));
        pass("no_addon_" + name, "Real client command observed with the expected permission and absent Keeper channels; server config bytes/revision remained unchanged. Client report separately verifies native feedback.");
        publish();
    }

    private static void arm(ServerPlayer player, String name) throws Exception {
        real(player);
        require(prepared && ACTION_NAMES.contains(name) && !RESULTS.has(name) && (action == null || action.verified), "Invalid or overlapping input scenario");
        require(!CarryOnDataManager.getCarryData(player).isKeyPressed(), "Release native Carry On key before changing scenario");
        require(player.containerMenu == player.inventoryMenu, "Close the real inventory before setup advances");
        if (name.equals("protected_operator")) server.getPlayerList().op(player.getGameProfile());
        else server.getPlayerList().deop(player.getGameProfile());
        boolean canBreak = !name.startsWith("protected_");
        KeeperValues previous = KeeperService.values();
        if (previous.canBreak() != canBreak) {
            KeeperService.apply(server, new KeeperValues(previous.enableSpawning(), canBreak, previous.spawnRates(), previous.tierWeights()), KeeperService.revision());
        }
        BlockPos target = switch (name) {
            case "protected_ordinary", "protected_operator", "unprotected_native" -> DEN;
            case "adventure" -> ADVENTURE;
            case "chest_place" -> DESTINATION.below();
            case "placed_open" -> DESTINATION;
            default -> CHEST;
        };
        require(CarryOnDataManager.getCarryData(player).isCarrying() == name.equals("chest_place"), "Unexpected carried state before scenario");
        player.teleportTo(server.overworld(), target.getX() + 0.5, 200, target.getZ() + 2.0, Set.of(), 180, name.equals("chest_place") ? 50 : 35);
        action = new Action(name, target, player);
        publish();
    }

    /** Native Carry On packet handler RETURN observation only; never writes carried data. */
    public static void keyPacket(ServerPlayer player, boolean pressed) {
        if (!owned(player) || server == null || failed || finished) return;
        if (pressed) keyDowns++; else keyUps++;
    }

    /** Called immediately before the native NeoForge Carry On event handler invokes pickup. */
    public static void pickupEntry(ServerPlayer player, BlockPos pos) {
        if (!observed(player, pos)) return;
        action.pickupEntries++;
        if (PickupHandler.canCarryGeneral(player)) action.validGeneralEntries++;
        action.lastEntryTick = tick;
    }

    /** First original PickupHandler operation, after the unchanged Keeper HEAD guard. */
    public static void originalBody(ServerPlayer player, BlockPos pos) {
        if (observed(player, pos)) action.originalEntries++;
    }

    /** Native Carry On event handler invokes placement; no result is forced. */
    public static void placementEntry(ServerPlayer player, BlockPos pos) {
        if (observed(player, pos)) { action.placementEntries++; action.lastEntryTick = tick; }
    }

    private static boolean observed(ServerPlayer player, BlockPos pos) {
        return server != null && owned(player) && !failed && !finished && action != null && !action.verified && action.target.equals(pos);
    }

    private static void verify(ServerPlayer player) throws Exception {
        real(player);
        require(action != null && !action.verified, "No pending native input to verify");
        Action a = action;
        require(tick - a.lastEntryTick >= 4 && a.lastEntryTick >= a.started, "Wait for the actual server interaction and subsequent ticks");
        require(a.controls.equals(controls()), "Tested client interaction changed server settings");
        require(drops() == a.drops, "Native interaction created stray dropped items");
        var carry = CarryOnDataManager.getCarryData(player);
        boolean usesKey = !Set.of("chest_open", "placed_open", "chest_place").contains(a.name);
        require(carry.isKeyPressed() == usesKey, "Wrong native key state at verification");
        if (usesKey) require(keyDowns > a.keyDowns && a.validGeneralEntries > 0, "The real key packet/general pickup preconditions were not observed");
        if (a.name.equals("chest_place")) {
            require(a.placementEntries > 0 && !carry.isCarrying(), "Native placement did not clear carried state");
            require(server.overworld().isEmptyBlock(CHEST), "Chest source reappeared after placement");
            sentinel(DESTINATION);
        } else {
            require(a.pickupEntries > 0, "Real client did not enter Carry On's native right-click event handler");
            if (a.name.equals("chest_pickup")) {
                require(a.originalEntries > 0 && carry.isCarrying() && carry.getBlock().is(Blocks.CHEST)
                        && server.overworld().isEmptyBlock(CHEST), "The native chest pickup did not carry exactly its removed source");
            } else if (a.name.equals("chest_open") || a.name.equals("placed_open")) {
                require(a.originalEntries > 0 && a.validGeneralEntries == 0 && !carry.isCarrying()
                        && player.containerMenu != player.inventoryMenu, "Ordinary non-carry right click did not open the chest");
                sentinel(a.target);
            } else {
                boolean shouldProtect = !a.name.equals("unprotected_native");
                require(a.protectedAtStart == shouldProtect, "Wrong Keeper protection policy for the control");
                require(shouldProtect ? a.originalEntries == 0 : a.originalEntries > 0,
                        "The protected HEAD guard / native exclusion control did not take the expected distinct path");
                require(!carry.isCarrying() && server.overworld().getBlockEntity(a.target) == a.originalEntity
                        && server.overworld().getBlockState(a.target).equals(a.originalState)
                        && a.originalTag.equals(a.originalEntity.saveWithFullMetadata(server.overworld().registryAccess())),
                        "Rejected native pickup changed or cloned the source crystal");
            }
        }
        a.verified = true;
        JsonObject result = a.json(player);
        result.addProperty("passed", true);
        RESULTS.add(a.name, result);
        pass("native_client_" + a.name, switch (a.name) {
            case "protected_ordinary", "protected_operator" -> "Actual empty-hand Shift/right-click reached Carry On on the server, then Keeper denied before its original body. Same source entity, block and saved NBT; no carried clone or drops.";
            case "unprotected_native" -> "Actual Shift/right-click reached the original Carry On body with Keeper permitting the ordinary crystal; the existing native relocation exclusion still refused it. No rule was weakened.";
            case "adventure" -> "With ordinary breaking enabled, the adventure-marked crystal remained protected against the ordinary client's real Carry On input, before the original pickup body.";
            case "chest_pickup" -> "Actual Shift/right-click picked up the ordinary chest through Carry On, removed its source once and synchronized carried data to the real client.";
            case "chest_place" -> "Actual empty-hand right-click invoked native Carry On placement, cleared carrying, kept the source empty and preserved the chest name and all sentinel inventory without drops.";
            default -> "Ordinary right-click without the Carry key opened the actual native chest menu with the expected name and sentinel inventory.";
        });
        publish();
    }

    private static void sentinel(BlockPos pos) {
        require(server.overworld().getBlockEntity(pos) instanceof ChestBlockEntity, "Missing sentinel chest");
        ChestBlockEntity chest = (ChestBlockEntity) server.overworld().getBlockEntity(pos);
        require(chest.getCustomName() != null && "Carry fixture sentinel".equals(chest.getCustomName().getString()), "Carried custom name was lost");
        require(chest.getItem(0).is(Items.EMERALD) && chest.getItem(0).getCount() == 13
                && chest.getItem(5).is(Items.DIAMOND) && chest.getItem(5).getCount() == 2, "Carried inventory changed");
        for (int slot = 0; slot < chest.getContainerSize(); slot++) if (slot != 0 && slot != 5) require(chest.getItem(slot).isEmpty(), "Unexpected chest contents or duplicate");
    }

    private static int drops() { return server.overworld().getEntitiesOfClass(ItemEntity.class, AREA).stream().mapToInt(entity -> entity.getItem().getCount()).sum(); }

    private static JsonObject controls() throws Exception {
        JsonObject value = new JsonObject();
        value.addProperty("revision", KeeperService.revision());
        value.addProperty("file_sha256", CoexistEvidence.sha256(KeeperService.configPath()));
        value.add("values", KeeperService.values().toJson());
        return value;
    }

    private static JsonObject snapshot(ServerPlayer player) throws Exception {
        JsonObject value = new JsonObject(), p = new JsonObject(), info = new JsonObject();
        value.addProperty("tick", tick); value.addProperty("prepared", prepared);
        info.addProperty("dedicated", server instanceof DedicatedServer);
        info.addProperty("has_fake_players", server.getPlayerList().getPlayers().stream().anyMatch(FakePlayer.class::isInstance));
        value.add("server", info);
        p.addProperty("present", player != null);
        if (player != null) {
            var carry = CarryOnDataManager.getCarryData(player);
            p.addProperty("op_level2", player.hasPermissions(2)); p.addProperty("fake_player", player instanceof FakePlayer);
            p.addProperty("real_channel", player.connection.getConnection().channel() != null);
            p.addProperty("connected", player.connection.getConnection().isConnected());
            p.addProperty("settings_channel", player.connection.hasChannel(KeeperNetwork.SnapshotPayload.TYPE));
            p.addProperty("carrying", carry.isCarrying()); p.addProperty("carry_key_pressed", carry.isKeyPressed());
            p.addProperty("container_open", player.containerMenu != player.inventoryMenu);
            p.addProperty("x", player.getX()); p.addProperty("y", player.getY()); p.addProperty("z", player.getZ());
        }
        value.add("player", p); value.add("controls", controls());
        value.addProperty("native_key_down_packets", keyDowns); value.addProperty("native_key_up_packets", keyUps);
        value.add("actions", RESULTS.deepCopy()); value.add("marks", MARKS.deepCopy());
        if (action != null && player != null) value.add("action", action.json(player));
        value.addProperty("status", failed ? "failed" : finished ? "passed" : "running");
        return value;
    }

    private static void publish() throws Exception { CoexistEvidence.write("server-state.json", snapshot(server.getPlayerList().getPlayerByName(CoexistEvidence.PLAYER))); }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        if (server == null || event.getServer() != server || failed || finished) return;
        tick++;
        if (tick % 5 == 0) try { publish(); } catch (Throwable failure) { fail(failure); }
    }

    private static void finish() throws Exception {
        ServerPlayer player = server.getPlayerList().getPlayerByName(CoexistEvidence.PLAYER);
        require(player != null, "Owned real client disconnected"); real(player);
        require(RESULTS.keySet().equals(ACTION_NAMES) && MARKS.size() == 2, "Missing new coexistence checks");
        require(!player.hasPermissions(2) && !CarryOnDataManager.getCarryData(player).isCarrying()
                && !CarryOnDataManager.getCarryData(player).isKeyPressed(), "Final ordinary-player state is wrong");
        require(player.getInventory().isEmpty(), "Native carrying leaked items into the player inventory");
        require(drops() == 0 && server.overworld().isEmptyBlock(CHEST), "Source or drops duplicated");
        sentinel(DESTINATION);
        finished = true; publish();
        JsonObject report = report(true); report.add("final_state", CoexistEvidence.read("server-state.json"));
        CoexistEvidence.write("server-results.json", report);
        System.out.println("RAIDKEEPER_COEXIST_SERVER_PASS");
    }

    private static void pass(String name, String scope) {
        JsonObject value = new JsonObject(); value.addProperty("check", name); value.addProperty("status", "passed"); value.addProperty("scope", scope); CHECKS.add(value);
        System.out.println("RAIDKEEPER_COEXIST_SERVER_CHECK " + name + " " + scope);
    }

    private static JsonObject report(boolean passed) {
        JsonObject report = CoexistEvidence.provenance("Only no-Keeper client coexistence and native Carry On client-entry checks. Explicit disposable controls; no live or archived raid preset imported. Inactive ordinary/adventure-marked native blocks are movement fixtures, not a repeated raid lifecycle.");
        report.addProperty("passed", passed); report.add("checks", CHECKS.deepCopy()); report.add("actions", RESULTS.deepCopy());
        report.add("runtime_identity", identity); report.add("marks", MARKS.deepCopy());
        return report;
    }

    private static void fail(Throwable failure) {
        failed = true; failure.printStackTrace();
        try { JsonObject report = report(false); report.addProperty("error", failure.toString()); CoexistEvidence.write("server-results.json", report); }
        catch (Throwable secondary) { secondary.printStackTrace(); }
    }

    private static void require(boolean condition, String message) { CoexistEvidence.require(condition, message); }
    @FunctionalInterface private interface CheckedAction { void run() throws Exception; }

    private static final class Action {
        final String name; final BlockPos target; final BlockEntity originalEntity; final BlockState originalState;
        final CompoundTag originalTag; final JsonObject controls; final int drops, keyDowns;
        final long started; final boolean protectedAtStart, operator;
        int pickupEntries, originalEntries, placementEntries, validGeneralEntries;
        long lastEntryTick = -1; boolean verified;
        Action(String name, BlockPos target, ServerPlayer player) throws Exception {
            this.name = name; this.target = target; this.started = tick; this.keyDowns = CoexistServer.keyDowns;
            originalEntity = server.overworld().getBlockEntity(target); originalState = server.overworld().getBlockState(target);
            originalTag = originalEntity == null ? new CompoundTag() : originalEntity.saveWithFullMetadata(server.overworld().registryAccess());
            controls = controls(); drops = drops(); operator = player.hasPermissions(2);
            protectedAtStart = KeeperProtection.isProtected(server.overworld(), target, originalState);
        }
        JsonObject json(ServerPlayer player) {
            JsonObject value = new JsonObject(); value.addProperty("name", name); value.addProperty("verified", verified);
            value.addProperty("x", target.getX()); value.addProperty("y", target.getY()); value.addProperty("z", target.getZ());
            value.addProperty("started_tick", started); value.addProperty("last_entry_tick", lastEntryTick);
            value.addProperty("pickup_entries", pickupEntries); value.addProperty("original_body_entries", originalEntries);
            value.addProperty("placement_entries", placementEntries); value.addProperty("valid_general_entries", validGeneralEntries);
            value.addProperty("keeper_protected_at_start", protectedAtStart); value.addProperty("operator_at_start", operator);
            value.addProperty("carry_key_down_packets_since_arm", CoexistServer.keyDowns - keyDowns);
            value.addProperty("source_entity_same", server.overworld().getBlockEntity(target) == originalEntity);
            value.addProperty("drops", drops());
            return value;
        }
    }
}
