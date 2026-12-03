package dev.anya.raidkeeper.adventureserver;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.necro.raid.dens.common.CobblemonRaidDens;
import com.necro.raid.dens.common.blocks.ModBlocks;
import com.necro.raid.dens.common.blocks.block.RaidCrystalBlock;
import com.necro.raid.dens.common.blocks.entity.RaidCrystalBlockEntity;
import com.necro.raid.dens.common.data.raid.RaidCycleMode;
import com.necro.raid.dens.common.raids.helpers.RaidHelper;
import com.necro.raid.dens.common.raids.helpers.RaidRegionHelper;
import com.necro.raid.dens.common.registry.CustomRaidRegistries;
import dev.anya.raidkeeper.adventure.AdventureEvidence;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.level.BlockEvent;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** One initial synthetic seed, then passive native break/logout/login observations.
 * This class never removes, repairs, replaces or respawns the tested den. */
public final class AdventureRemoval {
    private static final JsonObject OBSERVATION = new JsonObject();
    private static final JsonArray EVENTS = new JsonArray();
    private static final AABB BOUNDS = new AABB(0,199,0,17,206,17);
    private static ServerLevel level;
    private static ServerPlayer originalPlayer, reconnectedPlayer;
    private static RaidCrystalBlockEntity originalEntity;
    private static UUID owner, denId;
    private static Vec3 home;
    private static Map<BlockPos,String> before;
    private static boolean requested, ready, completed;
    private static int lastTick = -1, breakCalls, breakTick = -1, removedTick = -1;
    private static int beforeLogoutTicks, offlineTicks, afterReconnectTicks, logoutCount, reconnectCount;

    private AdventureRemoval() {}

    public static void seed(ServerPlayer player) {
        require(AdventureEvidence.removalReconnectPath() && !requested && player.hasPermissions(2), "Owned removal precondition only once");
        AdventureServer.real(player); requested = true; level = player.serverLevel();
        require(level.dimension().equals(Level.OVERWORLD) && level.isEmptyBlock(AdventureServer.DEN), "Fresh synthetic target required");
        require(!CobblemonRaidDens.CONFIG.enable_spawning && CobblemonRaidDens.CONFIG.can_break, "Removal requires the explicit breakable startup fixture");
        CustomRaidRegistries.RAID_REGISTRY.requestRaidBoss(ResourceLocation.parse(AdventureServer.MAGIKARP), boss -> {
            require(!ready && !boss.isAdventure() && AdventureServer.MAGIKARP.equals(boss.getId().toString()), "Unexpected embedded ordinary boss");
            var state = ModBlocks.RAID_CRYSTAL_BLOCK.value().defaultBlockState()
                    .setValue(RaidCrystalBlock.ACTIVE,true).setValue(RaidCrystalBlock.CAN_RESET,false)
                    .setValue(RaidCrystalBlock.CYCLE_MODE,RaidCycleMode.NONE)
                    .setValue(RaidCrystalBlock.RAID_TYPE,boss.getType()).setValue(RaidCrystalBlock.RAID_TIER,boss.getTier())
                    .setValue(RaidCrystalBlock.IS_ADVENTURE,false).setValue(RaidCrystalBlock.IS_NATURAL,true);
            require(level.setBlock(AdventureServer.DEN,state,3), "Synthetic ordinary-den seed failed");
            originalEntity = AdventureServer.crystal(); originalEntity.setRaidBoss(boss.getId(),level.getGameTime()); originalEntity.setChanged();
            require(!originalEntity.isInProgress() && originalEntity.getPlayerCount() == 0 && originalEntity.getBlockState().getDestroySpeed(level,AdventureServer.DEN) > 0, "Seed must be idle and normally mineable");
            originalPlayer = player; owner = player.getUUID(); denId = originalEntity.getUuid(); home = player.position();
            player.getInventory().clearContent(); player.getInventory().setItem(0,new ItemStack(Items.NETHERITE_PICKAXE));
            player.getInventory().selected = 0; player.inventoryMenu.broadcastChanges();
            player.server.getPlayerList().deop(player.getGameProfile());
            before = snapshot(); ready = true;
            require(countBlocks() == 1 && countEntities() == 1, "Exactly one seeded den required");
            OBSERVATION.addProperty("seed_ready",true); OBSERVATION.addProperty("seed_uuid",denId.toString());
            OBSERVATION.addProperty("seed_boss",boss.getId().toString());
            OBSERVATION.addProperty("setup_scope","One idle natural ordinary Magikarp den and one undamaged netherite pickaxe before deop; setup only, not repeated placement or permission evidence");
            OBSERVATION.addProperty("target","8,200,8"); OBSERVATION.addProperty("dimension","minecraft:overworld");
            OBSERVATION.addProperty("scan_bounds","x=0..16,y=199..205,z=0..16");
            OBSERVATION.addProperty("scanned_blocks",before.size()); OBSERVATION.addProperty("neighbor_blocks",before.size()-1);
            OBSERVATION.addProperty("before_den_blocks",1); OBSERVATION.addProperty("before_den_block_entities",1);
            OBSERVATION.addProperty("before_neighbors_sha256",hash(before,true));
            OBSERVATION.addProperty("before_volume_sha256",hash(before,false));
            OBSERVATION.addProperty("seed_nbt",originalEntity.saveWithoutMetadata(level.registryAccess()).toString());
            OBSERVATION.addProperty("seed_natural",true); OBSERVATION.addProperty("seed_adventure",false);
            OBSERVATION.addProperty("seed_in_progress",false); OBSERVATION.addProperty("seed_players",0);
            OBSERVATION.addProperty("seed_can_reset",false); OBSERVATION.addProperty("initial_tool_damage",0);
            persist();
        },level.getServer());
    }

    public static void breakAttempt(BlockEvent.BreakEvent event) {
        if (!ready || event.getLevel() != level || !(event.getPlayer() instanceof ServerPlayer player) || !owner.equals(player.getUUID())) return;
        require(AdventureServer.DEN.equals(event.getPos()) && ++breakCalls == 1 && logoutCount == 0, "Only the target den may be mined once");
        AdventureServer.real(player);
        require(player == originalPlayer && !player.hasPermissions(2) && player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL
                && player.getMainHandItem().is(Items.NETHERITE_PICKAXE), "Expected ordinary Survival mining with the setup pickaxe");
        require(!event.isCanceled() && level.getBlockEntity(event.getPos()) == originalEntity
                && denId.equals(originalEntity.getUuid()) && !originalEntity.isInProgress() && originalEntity.getPlayerCount() == 0,
                "Native break was denied or targeted a different/non-idle den");
        breakTick = level.getServer().getTickCount();
        JsonObject entry = event("native_break_event",player); entry.addProperty("canceled",event.isCanceled());
        entry.addProperty("den_uuid",denId.toString()); entry.addProperty("survival",true); entry.addProperty("operator",false);
        EVENTS.add(entry); persist();
    }

    public static void logout(ServerPlayer player) {
        if (!ready || completed || !owner.equals(player.getUUID())) return;
        require(player == originalPlayer && breakCalls == 1 && removedTick >= 0 && beforeLogoutTicks >= 100
                && ++logoutCount == 1 && reconnectCount == 0, "Disconnect must follow independently observed native removal");
        EVENTS.add(event("native_player_logout",player)); persist();
    }

    public static void login(ServerPlayer player) {
        if (!ready || completed || !owner.equals(player.getUUID())) return;
        AdventureServer.real(player);
        require(logoutCount == 1 && ++reconnectCount == 1 && offlineTicks >= 100 && player != originalPlayer
                && player.connection != originalPlayer.connection && !player.hasPermissions(2), "Reconnect must be the same ordinary profile on a fresh connection");
        reconnectedPlayer = player;
        JsonObject entry = event("native_player_reconnect",player);
        entry.addProperty("same_profile",true); entry.addProperty("new_server_player_and_connection",true);
        entry.addProperty("offline_server_ticks",offlineTicks); EVENTS.add(entry); persist();
    }

    public static JsonObject observe(ServerPlayer player) {
        JsonObject result = new JsonObject(); result.addProperty("prepared",ready);
        if (!ready) { result.add("removal",OBSERVATION.deepCopy()); return result; }
        int now = level.getServer().getTickCount();
        if (now != lastTick) {
            require(!CobblemonRaidDens.CONFIG.enable_spawning && CobblemonRaidDens.CONFIG.can_break, "Synthetic controls changed after setup");
            Map<BlockPos,String> after = snapshot(); JsonArray changed = new JsonArray();
            for (var entry : before.entrySet()) if (!entry.getValue().equals(after.get(entry.getKey()))) {
                BlockPos pos = entry.getKey(); require(pos.equals(AdventureServer.DEN), "Mining/reconnect changed a neighboring block/entity: "+pos);
                changed.add(pos.getX()+","+pos.getY()+","+pos.getZ());
            }
            require(hash(before,true).equals(hash(after,true)), "Neighbor snapshot changed");
            int blocks = countBlocks(), entities = countEntities();
            boolean absent = level.isEmptyBlock(AdventureServer.DEN) && level.getBlockEntity(AdventureServer.DEN) == null;
            if (removedTick >= 0) require(absent, "Removed den reappeared");
            if (absent) {
                require(breakCalls == 1 && blocks == 0 && entities == 0 && changed.size() == 1 && originalEntity.isRemoved(), "Native removal left a ghost or duplicate den");
                if (removedTick < 0) removedTick = now;
                if (logoutCount == 0) beforeLogoutTicks++;
                else if (reconnectCount == 0) {
                    require(player == null, "Owned profile remained online after logout"); offlineTicks++;
                } else if (player == reconnectedPlayer) afterReconnectTicks++;
                else throw new IllegalStateException("Unexpected player during reconnect observation");
                require(!RaidHelper.ACTIVE_RAIDS.containsKey(denId) && RaidRegionHelper.getRegion(denId) == null, "Removed idle den acquired stale raid state");
            } else {
                require(removedTick < 0 && blocks == 1 && entities == 1 && level.getBlockEntity(AdventureServer.DEN) == originalEntity,
                        "Seeded den changed before normal removal");
                if (breakCalls == 1) require(now-breakTick < 20, "Native allowed break did not remove the den");
            }
            int worldItems = level.getEntitiesOfClass(ItemEntity.class,BOUNDS,e -> e.isAlive() && e.getItem().is(ModBlocks.RAID_CRYSTAL_BLOCK.value().asItem()))
                    .stream().mapToInt(e -> e.getItem().getCount()).sum();
            require(worldItems == 0, "Natural den removal created an unexpected den item");
            if (player != null) {
                AdventureServer.real(player);
                require(owner.equals(player.getUUID()) && !player.hasPermissions(2) && player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL,
                        "Removal/reconnect requires the same ordinary Survival player");
                require(player.serverLevel() == level && player.position().distanceToSqr(home) < 0.01, "Reconnect moved the stationary player from the original den area");
                int denItems = 0, tools = 0;
                for (int slot=0;slot<player.getInventory().getContainerSize();slot++) {
                    ItemStack stack = player.getInventory().getItem(slot);
                    if (stack.is(ModBlocks.RAID_CRYSTAL_BLOCK.value().asItem())) denItems += stack.getCount();
                    if (stack.is(Items.NETHERITE_PICKAXE)) tools += stack.getCount();
                }
                require(denItems == 0 && tools == 1 && player.getMainHandItem().is(Items.NETHERITE_PICKAXE), "Unexpected den item or changed tool count");
                if (absent) require(player.getMainHandItem().getDamageValue() == 1, "Native one-block mining did not charge one tool use");
                OBSERVATION.addProperty("inventory_den_items",denItems); OBSERVATION.addProperty("tool_count",tools);
                OBSERVATION.addProperty("tool_damage",player.getMainHandItem().getDamageValue());
                OBSERVATION.addProperty("same_home",true); OBSERVATION.addProperty("ordinary_player",true);
            }
            OBSERVATION.addProperty("den_blocks",blocks); OBSERVATION.addProperty("den_block_entities",entities);
            OBSERVATION.addProperty("source_air",absent); OBSERVATION.addProperty("original_block_entity_removed",originalEntity.isRemoved());
            OBSERVATION.addProperty("world_den_items",worldItems); OBSERVATION.addProperty("neighbors_unchanged",true);
            OBSERVATION.add("changed_positions",changed); OBSERVATION.addProperty("after_neighbors_sha256",hash(after,true));
            OBSERVATION.addProperty("after_volume_sha256",hash(after,false));
            OBSERVATION.addProperty("old_uuid_session_absent",!RaidHelper.ACTIVE_RAIDS.containsKey(denId));
            OBSERVATION.addProperty("old_uuid_region_absent",RaidRegionHelper.getRegion(denId) == null);
            OBSERVATION.addProperty("natural_generation_disabled",true); OBSERVATION.addProperty("ordinary_breaking_enabled",true);
            OBSERVATION.addProperty("last_observed_tick",now); lastTick = now;
        }
        completed = removedTick >= 0 && breakCalls == 1 && beforeLogoutTicks >= 100 && offlineTicks >= 100 && afterReconnectTicks >= 100
                && logoutCount == 1 && reconnectCount == 1 && player == reconnectedPlayer;
        OBSERVATION.addProperty("native_break_calls",breakCalls); OBSERVATION.addProperty("break_server_tick",breakTick);
        OBSERVATION.addProperty("removed_server_tick",removedTick); OBSERVATION.addProperty("pre_disconnect_stable_ticks",beforeLogoutTicks);
        OBSERVATION.addProperty("offline_server_ticks",offlineTicks); OBSERVATION.addProperty("post_reconnect_stable_ticks",afterReconnectTicks);
        OBSERVATION.addProperty("logout_count",logoutCount); OBSERVATION.addProperty("reconnect_count",reconnectCount);
        OBSERVATION.addProperty("same_profile_new_connection",reconnectedPlayer != null && reconnectedPlayer != originalPlayer && reconnectedPlayer.connection != originalPlayer.connection);
        OBSERVATION.addProperty("post_input_fixture_mutations",0); OBSERVATION.addProperty("completed",completed);
        OBSERVATION.add("native_events",EVENTS.deepCopy()); result.add("removal",OBSERVATION.deepCopy());
        if (now%20 == 0 || completed) persist();
        return result;
    }

    private static JsonObject event(String name,ServerPlayer player) {
        JsonObject value = new JsonObject(); value.addProperty("event",name); value.addProperty("server_tick",level.getServer().getTickCount());
        value.addProperty("profile_uuid",player.getUUID().toString()); return value;
    }
    private static Map<BlockPos,String> snapshot() {
        Map<BlockPos,String> result = new LinkedHashMap<>();
        for (int x=0;x<=16;x++) for (int y=199;y<=205;y++) for (int z=0;z<=16;z++) {
            BlockPos pos = new BlockPos(x,y,z); var entity = level.getBlockEntity(pos);
            result.put(pos,level.getBlockState(pos).toString()+"|"+(entity == null ? "none" : entity.saveWithoutMetadata(level.registryAccess()).toString()));
        }
        return result;
    }
    private static int countBlocks() { int n=0; for (BlockPos pos:before.keySet()) if (level.getBlockState(pos).is(ModBlocks.RAID_CRYSTAL_BLOCK.value())) n++; return n; }
    private static int countEntities() { int n=0; for (BlockPos pos:before.keySet()) if (level.getBlockEntity(pos) instanceof RaidCrystalBlockEntity) n++; return n; }
    private static String hash(Map<BlockPos,String> values,boolean neighbors) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (var entry:values.entrySet()) if (!neighbors || !entry.getKey().equals(AdventureServer.DEN)) {
                BlockPos pos = entry.getKey(); digest.update((pos.getX()+","+pos.getY()+","+pos.getZ()+"="+entry.getValue()+"\n").getBytes(StandardCharsets.UTF_8));
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception failure) { throw new IllegalStateException(failure); }
    }
    private static void persist() {
        try { JsonObject value = AdventureEvidence.provenance("Passive ordinary mining and same-profile reconnect observations; no removal, repair or respawn setter");
            value.add("observation",OBSERVATION.deepCopy()); value.add("native_events",EVENTS.deepCopy()); AdventureEvidence.write("server-removal-reconnect.json",value);
        } catch (Exception failure) { throw new IllegalStateException(failure); }
    }
    public static boolean completed() { return completed; }
    private static void require(boolean value,String message) { AdventureEvidence.require(value,message); }
}
