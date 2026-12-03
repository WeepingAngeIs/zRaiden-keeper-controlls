package dev.anya.raidkeeper.adventureserver;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.context.CommandContext;
import com.necro.raid.dens.common.CobblemonRaidDens;
import com.necro.raid.dens.common.blocks.ModBlocks;
import com.necro.raid.dens.common.blocks.block.RaidCrystalBlock;
import com.necro.raid.dens.common.blocks.entity.RaidCrystalBlockEntity;
import com.necro.raid.dens.common.data.raid.RaidCycleMode;
import com.necro.raid.dens.common.registry.CustomRaidRegistries;
import dev.anya.raidkeeper.adventure.AdventureEvidence;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** One explicit fixture seed, then passive observations of the supported native
 * occupied-den update. No post-input block, boss or outcome setter. */
public final class AdventureOccupiedUpdate {
    public static final String COMMAND = "crd dens 8 200 8 boss cobblemonraiddens:aerodactyl NONE false";
    private static final JsonObject OBSERVATION = new JsonObject();
    private static Map<BlockPos,String> before;
    private static ServerLevel level;
    private static UUID denId;
    private static RaidCrystalBlockEntity originalEntity;
    private static int existingCalls;
    private static boolean seedRequested, seedReady;
    private static int calls, returns, firstTick = -1, lastTick = -1;
    private static boolean completed;
    private AdventureOccupiedUpdate() {}

    /** Explicit precondition only: no fresh-placement case is run or claimed. */
    public static void seed(ServerPlayer player) {
        require(AdventureEvidence.occupiedUpdatePath() && !seedRequested && player.hasPermissions(2),"Owned occupied-den setup only once");
        AdventureServer.real(player); seedRequested=true; level=player.serverLevel();
        require(level.dimension().equals(Level.OVERWORLD) && level.isEmptyBlock(AdventureServer.DEN),"Fresh synthetic setup target required");
        CustomRaidRegistries.RAID_REGISTRY.requestRaidBoss(ResourceLocation.parse(AdventureServer.MAGIKARP), boss -> {
            require(!seedReady && AdventureServer.MAGIKARP.equals(boss.getId().toString()) && !boss.isAdventure(),"Unexpected embedded setup boss");
            var state=ModBlocks.RAID_CRYSTAL_BLOCK.value().defaultBlockState()
                    .setValue(RaidCrystalBlock.ACTIVE,true).setValue(RaidCrystalBlock.CAN_RESET,false)
                    .setValue(RaidCrystalBlock.CYCLE_MODE,RaidCycleMode.CONFIG)
                    .setValue(RaidCrystalBlock.RAID_TYPE,boss.getType()).setValue(RaidCrystalBlock.RAID_TIER,boss.getTier())
                    .setValue(RaidCrystalBlock.IS_ADVENTURE,false);
            require(level.setBlock(AdventureServer.DEN,state,3),"Synthetic occupied-den setup failed");
            originalEntity=AdventureServer.crystal();originalEntity.setRaidBoss(boss.getId(),level.getGameTime());
            originalEntity.setChanged();denId=originalEntity.getUuid();seedReady=true;
            OBSERVATION.addProperty("seed_ready",true);OBSERVATION.addProperty("seed_uuid",denId.toString());
            OBSERVATION.addProperty("setup_scope","One fixture-seeded ordinary Magikarp den using native boss data; this is a precondition, not fresh-placement evidence");
            OBSERVATION.add("seed_settings",settings(originalEntity));persist();
        },level.getServer());
    }

    public static void enter(CommandContext<CommandSourceStack> context, BlockPos pos, ServerLevel world,
                             ResourceLocation boss, RaidCycleMode mode, boolean canReset) {
        if (!AdventureEvidence.occupiedUpdatePath()) return;
        require(seedReady && ++calls == 1, "Expected one update of the seeded occupied den");
        require(context.getSource().getEntity() instanceof ServerPlayer, "Native operator must be a real player");
        ServerPlayer player = (ServerPlayer) context.getSource().getEntity(); AdventureServer.real(player);
        require(player.hasPermissions(2) && !player.hasPermissions(3), "Native input must be OP2");
        require(COMMAND.equals(context.getInput()) && pos.equals(AdventureServer.DEN)
                && world.dimension().equals(Level.OVERWORLD) && player.serverLevel() == world
                && AdventureServer.AERODACTYL.equals(boss.toString()) && mode == RaidCycleMode.NONE && !canReset,
                "Unexpected native command, target, dimension or boss");
        require(world.getBlockEntity(pos) == originalEntity && denId.equals(originalEntity.getUuid())
                && world.getBlockState(pos.below()).is(Blocks.SMOOTH_STONE),"Update must target the same occupied den on the valid platform");
        require(AdventureServer.MAGIKARP.equals(originalEntity.getRaidBossLocation().toString())
                && originalEntity.getBlockState().getValue(RaidCrystalBlock.CYCLE_MODE) == RaidCycleMode.CONFIG
                && !originalEntity.getBlockState().getValue(RaidCrystalBlock.IS_ADVENTURE)
                && !originalEntity.getBlockState().getValue(RaidCrystalBlock.CAN_RESET)
                && originalEntity.getBlockState().getValue(RaidCrystalBlock.ACTIVE)
                && originalEntity.getClears() == 0,"Unexpected pre-update settings");
        require(!CobblemonRaidDens.CONFIG.enable_spawning && !CobblemonRaidDens.CONFIG.can_break, "Synthetic controls changed");
        level = world; before = snapshot();
        require(countBlocks() == 1 && countEntities() == 1, "Occupied precondition must contain exactly one den");
        OBSERVATION.addProperty("native_command",context.getInput());
        OBSERVATION.addProperty("native_operator_level",2);
        OBSERVATION.addProperty("dimension",world.dimension().location().toString());
        OBSERVATION.addProperty("target","8,200,8");
        OBSERVATION.addProperty("target_was_occupied_den",true); OBSERVATION.addProperty("valid_floor",true);
        OBSERVATION.addProperty("scan_bounds","x=0..16,y=199..205,z=0..16");
        OBSERVATION.addProperty("scanned_blocks",before.size()); OBSERVATION.addProperty("neighbor_blocks",before.size()-1);
        OBSERVATION.addProperty("before_den_blocks",1); OBSERVATION.addProperty("before_den_block_entities",1);
        OBSERVATION.add("before_settings",settings(originalEntity));
        OBSERVATION.addProperty("before_volume_sha256",hash(before,false));
        OBSERVATION.addProperty("before_neighbors_sha256",hash(before,true));
        OBSERVATION.addProperty("command_server_tick",level.getServer().getTickCount());
        persist();
    }
    public static void existingBranch(RaidCrystalBlockEntity entity,BlockPos pos,ResourceLocation boss,RaidCycleMode mode,boolean canReset) {
        if(!AdventureEvidence.occupiedUpdatePath())return;
        require(seedReady && calls==1 && ++existingCalls==1 && entity==originalEntity && pos.equals(AdventureServer.DEN)
                && AdventureServer.AERODACTYL.equals(boss.toString()) && mode==RaidCycleMode.NONE && !canReset,
                "Expected exactly one native createRaidDenFromExisting branch on the original block entity");
        OBSERVATION.addProperty("native_existing_branch_calls",existingCalls);persist();
    }
    public static void returned(int result) {
        if (!AdventureEvidence.occupiedUpdatePath()) return;
        require(++returns == 1 && calls == 1 && existingCalls == 1 && result == 1,"Native occupied update did not return one success");
        OBSERVATION.addProperty("native_return",result); persist();
    }
    public static void prepare(ServerPlayer player) throws Exception {
        observe(player);
        require(flag(OBSERVATION,"update_verified") && player.hasPermissions(2),"Prove the occupied update before supplying the owned party/key");
        AdventureRaid.prepare(player);
    }
    public static JsonObject observe(ServerPlayer player) {
        JsonObject raid = AdventureRaid.observe(player);
        if (level != null && calls == 1 && returns == 1 && level.getBlockEntity(AdventureServer.DEN) instanceof RaidCrystalBlockEntity den) {
            int now = level.getServer().getTickCount();
            require(den == originalEntity && denId.equals(den.getUuid()),"Native update replaced the existing block entity identity");
            // Native registry resolution may complete on a later server tick.
            if (!AdventureServer.AERODACTYL.equals(den.getRaidBossLocation().toString())) {
                require(now-OBSERVATION.get("command_server_tick").getAsInt()<100,"Native occupied update never applied");
                raid.add("occupied_update",OBSERVATION.deepCopy());return raid;
            }
            if (lastTick != now) {
                require(den.getRaidBossLocation() != null && AdventureServer.AERODACTYL.equals(den.getRaidBossLocation().toString())
                        && den.getBlockState().getValue(RaidCrystalBlock.ACTIVE) && den.getBlockState().getValue(RaidCrystalBlock.IS_ADVENTURE)
                        && den.getBlockState().getValue(RaidCrystalBlock.CYCLE_MODE)==RaidCycleMode.NONE
                        && den.getBlockState().getValue(RaidCrystalBlock.RAID_TIER)==den.getRaidBoss().getTier()
                        && den.getBlockState().getValue(RaidCrystalBlock.RAID_TYPE)==den.getRaidBoss().getType()
                        && !den.getBlockState().getValue(RaidCrystalBlock.CAN_RESET) && den.getClears() == 0,
                        "Native update has the wrong intended boss, cycle, type, tier, adventure or reset state");
                Map<BlockPos,String> after = snapshot(); JsonArray changed = new JsonArray();
                for (var entry : before.entrySet()) if (!entry.getValue().equals(after.get(entry.getKey()))) {
                    BlockPos p = entry.getKey(); changed.add(p.getX()+","+p.getY()+","+p.getZ());
                    require(p.equals(AdventureServer.DEN),"Native occupied update changed a neighboring block/entity: "+p);
                }
                int blocks = countBlocks(), entities = countEntities();
                require(blocks == 1 && entities == 1 && changed.size() == 1,"Native occupied update missing or duplicated a den");
                if (firstTick < 0) firstTick = now;
                require(denId.equals(den.getUuid()),"Native occupied update replaced the observed den identity");
                require(hash(before,true).equals(hash(after,true)),"Neighbor snapshot differs");
                OBSERVATION.addProperty("uuid",denId.toString()); OBSERVATION.addProperty("den_blocks",blocks);
                OBSERVATION.addProperty("den_block_entities",entities); OBSERVATION.add("changed_positions",changed);
                OBSERVATION.addProperty("neighbors_unchanged",true); OBSERVATION.addProperty("same_den_uuid",true);
                OBSERVATION.addProperty("same_block_entity_object",den==originalEntity);
                OBSERVATION.add("after_settings",settings(den));
                OBSERVATION.addProperty("after_volume_sha256",hash(after,false));
                OBSERVATION.addProperty("after_neighbors_sha256",hash(after,true));
                OBSERVATION.addProperty("stable_server_ticks",now-firstTick);
                OBSERVATION.addProperty("first_update_tick",firstTick); OBSERVATION.addProperty("last_observed_tick",now);
                OBSERVATION.addProperty("update_verified",now-firstTick >= 100);
                OBSERVATION.addProperty("natural_generation_disabled",!CobblemonRaidDens.CONFIG.enable_spawning);
                require(!CobblemonRaidDens.CONFIG.enable_spawning && !CobblemonRaidDens.CONFIG.can_break,"Native occupied update altered synthetic controls");
                lastTick = now;
            }
            JsonArray instances = raid.has("instances") ? raid.getAsJsonArray("instances") : new JsonArray();
            boolean active = instances.size() == 1 && flag(instances.get(0).getAsJsonObject(),"battle_started")
                    && flag(instances.get(0).getAsJsonObject(),"send_out") && flag(raid,"battle_present")
                    && flag(raid,"participant") && flag(raid,"native_host_observed") && flag(raid,"in_raid_dimension")
                    && denId.toString().equals(raid.has("raid_id") ? raid.get("raid_id").getAsString() : "")
                    && player != null && !player.hasPermissions(2);
            completed = active && flag(OBSERVATION,"update_verified");
            OBSERVATION.addProperty("usable_native_battle",active); OBSERVATION.addProperty("completed",completed);
            if (active) OBSERVATION.addProperty("battle_id",raid.get("battle_id").getAsString());
            if (level.getServer().getTickCount()%20 == 0 || completed) persist();
        }
        OBSERVATION.addProperty("native_calls",calls); OBSERVATION.addProperty("native_returns",returns);
        raid.add("occupied_update",OBSERVATION.deepCopy()); return raid;
    }
    private static JsonObject settings(RaidCrystalBlockEntity den) {
        JsonObject r=new JsonObject();var state=den.getBlockState();
        r.addProperty("boss",den.getRaidBossLocation().toString());r.addProperty("cycle_mode",state.getValue(RaidCrystalBlock.CYCLE_MODE).name());
        r.addProperty("tier",state.getValue(RaidCrystalBlock.RAID_TIER).name());r.addProperty("type",state.getValue(RaidCrystalBlock.RAID_TYPE).name());
        r.addProperty("adventure",state.getValue(RaidCrystalBlock.IS_ADVENTURE));r.addProperty("active",state.getValue(RaidCrystalBlock.ACTIVE));
        r.addProperty("can_reset",state.getValue(RaidCrystalBlock.CAN_RESET));r.addProperty("clears",den.getClears());
        r.addProperty("uuid",den.getUuid().toString());r.addProperty("nbt",den.saveWithoutMetadata(level.registryAccess()).toString());return r;
    }
    private static Map<BlockPos,String> snapshot() {
        Map<BlockPos,String> result = new LinkedHashMap<>();
        for (int x=0;x<=16;x++) for (int y=199;y<=205;y++) for (int z=0;z<=16;z++) {
            BlockPos p = new BlockPos(x,y,z); var blockEntity = level.getBlockEntity(p);
            result.put(p,level.getBlockState(p).toString()+"|"+(blockEntity == null ? "none" : blockEntity.saveWithoutMetadata(level.registryAccess()).toString()));
        }
        return result;
    }
    private static int countBlocks() {
        int n=0; for (BlockPos p:before.keySet()) if (level.getBlockState(p).is(ModBlocks.RAID_CRYSTAL_BLOCK.value())) n++; return n;
    }
    private static int countEntities() {
        int n=0; for (BlockPos p:before.keySet()) if (level.getBlockEntity(p) instanceof RaidCrystalBlockEntity) n++; return n;
    }
    private static String hash(Map<BlockPos,String> values,boolean neighbors) {
        try {
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            for (var e:values.entrySet()) if (!neighbors || !e.getKey().equals(AdventureServer.DEN)) {
                BlockPos p=e.getKey(); digest.update((p.getX()+","+p.getY()+","+p.getZ()+"="+e.getValue()+"\n").getBytes(StandardCharsets.UTF_8));
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch(Exception failure) { throw new IllegalStateException(failure); }
    }
    private static void persist() {
        try {
            JsonObject report=AdventureEvidence.provenance("Passive occupied-update command and bounded volume observations; only the preexisting ordinary den is fixture-seeded before native input");
            report.add("observation",OBSERVATION.deepCopy()); AdventureEvidence.write("server-occupied-update.json",report);
        } catch(Exception failure) { throw new IllegalStateException(failure); }
    }
    public static boolean completed() { return completed; }
    private static boolean flag(JsonObject o,String k) { return o.has(k) && o.get(k).getAsBoolean(); }
    private static void require(boolean condition,String message) { AdventureEvidence.require(condition,message); }
}
