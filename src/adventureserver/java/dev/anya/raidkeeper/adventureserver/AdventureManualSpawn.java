package dev.anya.raidkeeper.adventureserver;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.context.CommandContext;
import com.necro.raid.dens.common.CobblemonRaidDens;
import com.necro.raid.dens.common.blocks.ModBlocks;
import com.necro.raid.dens.common.blocks.block.RaidCrystalBlock;
import com.necro.raid.dens.common.blocks.entity.RaidCrystalBlockEntity;
import com.necro.raid.dens.common.data.raid.RaidCycleMode;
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

/** Read-only command/placement observer. The only setup mutation delegates to the
 * existing owned party/key preparation, after the native spawn has been proved. */
public final class AdventureManualSpawn {
    public static final String COMMAND = "crd dens 8 200 8 boss cobblemonraiddens:aerodactyl NONE false";
    private static final JsonObject OBSERVATION = new JsonObject();
    private static Map<BlockPos,String> before;
    private static ServerLevel level;
    private static UUID denId;
    private static int calls, returns, firstTick = -1, lastTick = -1;
    private static boolean completed;
    private AdventureManualSpawn() {}

    public static void enter(CommandContext<CommandSourceStack> context, BlockPos pos, ServerLevel world,
                             ResourceLocation boss, RaidCycleMode mode, boolean canReset) {
        if (!AdventureEvidence.manualSpawnPath()) return;
        require(++calls == 1, "Unexpected second native spawn invocation");
        require(context.getSource().getEntity() instanceof ServerPlayer, "Native operator must be a real player");
        ServerPlayer player = (ServerPlayer) context.getSource().getEntity(); AdventureServer.real(player);
        require(player.hasPermissions(2) && !player.hasPermissions(3), "Native input must be OP2");
        require(COMMAND.equals(context.getInput()) && pos.equals(AdventureServer.DEN)
                && world.dimension().equals(Level.OVERWORLD) && player.serverLevel() == world
                && AdventureServer.AERODACTYL.equals(boss.toString()) && mode == RaidCycleMode.NONE && !canReset,
                "Unexpected native command, target, dimension or boss");
        require(world.isEmptyBlock(pos) && world.getBlockEntity(pos) == null
                && world.getBlockState(pos.below()).is(Blocks.SMOOTH_STONE), "Target must be fresh air above the existing valid platform");
        require(!CobblemonRaidDens.CONFIG.enable_spawning && !CobblemonRaidDens.CONFIG.can_break, "Synthetic controls changed");
        level = world; before = snapshot();
        require(countBlocks() == 0 && countEntities() == 0, "Fresh scan already contains a den");
        OBSERVATION.addProperty("native_command",context.getInput());
        OBSERVATION.addProperty("native_operator_level",2);
        OBSERVATION.addProperty("dimension",world.dimension().location().toString());
        OBSERVATION.addProperty("target","8,200,8");
        OBSERVATION.addProperty("target_was_air",true); OBSERVATION.addProperty("valid_floor",true);
        OBSERVATION.addProperty("scan_bounds","x=0..16,y=199..205,z=0..16");
        OBSERVATION.addProperty("scanned_blocks",before.size()); OBSERVATION.addProperty("neighbor_blocks",before.size()-1);
        OBSERVATION.addProperty("before_den_blocks",0); OBSERVATION.addProperty("before_den_block_entities",0);
        OBSERVATION.addProperty("before_volume_sha256",hash(before,false));
        OBSERVATION.addProperty("before_neighbors_sha256",hash(before,true));
        OBSERVATION.addProperty("command_server_tick",level.getServer().getTickCount());
        persist();
    }
    public static void returned(int result) {
        if (!AdventureEvidence.manualSpawnPath()) return;
        require(++returns == 1 && calls == 1 && result == 1,"Native spawn did not return one success");
        OBSERVATION.addProperty("native_return",result); persist();
    }
    public static void prepare(ServerPlayer player) throws Exception {
        observe(player);
        require(flag(OBSERVATION,"placement_verified") && player.hasPermissions(2),"Prove one native den before supplying the owned party/key");
        AdventureRaid.prepare(player);
    }
    public static JsonObject observe(ServerPlayer player) {
        JsonObject raid = AdventureRaid.observe(player);
        if (level != null && calls == 1 && returns == 1 && level.getBlockEntity(AdventureServer.DEN) instanceof RaidCrystalBlockEntity den) {
            int now = level.getServer().getTickCount();
            if (lastTick != now) {
                require(den.getRaidBossLocation() != null && AdventureServer.AERODACTYL.equals(den.getRaidBossLocation().toString())
                        && den.getBlockState().getValue(RaidCrystalBlock.ACTIVE) && den.getBlockState().getValue(RaidCrystalBlock.IS_ADVENTURE)
                        && !den.getBlockState().getValue(RaidCrystalBlock.CAN_RESET) && den.getClears() == 0,
                        "Native spawn has the wrong boss, activity or reset state");
                Map<BlockPos,String> after = snapshot(); JsonArray changed = new JsonArray();
                for (var entry : before.entrySet()) if (!entry.getValue().equals(after.get(entry.getKey()))) {
                    BlockPos p = entry.getKey(); changed.add(p.getX()+","+p.getY()+","+p.getZ());
                    require(p.equals(AdventureServer.DEN),"Native spawn changed a neighboring block/entity: "+p);
                }
                int blocks = countBlocks(), entities = countEntities();
                require(blocks == 1 && entities == 1 && changed.size() == 1,"Native spawn missing or duplicated a den");
                if (firstTick < 0) { firstTick = now; denId = den.getUuid(); }
                require(denId.equals(den.getUuid()),"Native spawn replaced the observed den identity");
                require(hash(before,true).equals(hash(after,true)),"Neighbor snapshot differs");
                OBSERVATION.addProperty("uuid",denId.toString()); OBSERVATION.addProperty("den_blocks",blocks);
                OBSERVATION.addProperty("den_block_entities",entities); OBSERVATION.add("changed_positions",changed);
                OBSERVATION.addProperty("neighbors_unchanged",true); OBSERVATION.addProperty("same_den_uuid",true);
                OBSERVATION.addProperty("after_volume_sha256",hash(after,false));
                OBSERVATION.addProperty("after_neighbors_sha256",hash(after,true));
                OBSERVATION.addProperty("stable_server_ticks",now-firstTick);
                OBSERVATION.addProperty("first_spawn_tick",firstTick); OBSERVATION.addProperty("last_observed_tick",now);
                OBSERVATION.addProperty("placement_verified",now-firstTick >= 100);
                OBSERVATION.addProperty("natural_generation_disabled",!CobblemonRaidDens.CONFIG.enable_spawning);
                require(!CobblemonRaidDens.CONFIG.enable_spawning && !CobblemonRaidDens.CONFIG.can_break,"Native spawn altered synthetic controls");
                lastTick = now;
            }
            JsonArray instances = raid.has("instances") ? raid.getAsJsonArray("instances") : new JsonArray();
            boolean active = instances.size() == 1 && flag(instances.get(0).getAsJsonObject(),"battle_started")
                    && flag(instances.get(0).getAsJsonObject(),"send_out") && flag(raid,"battle_present")
                    && flag(raid,"participant") && flag(raid,"native_host_observed") && flag(raid,"in_raid_dimension")
                    && denId.toString().equals(raid.has("raid_id") ? raid.get("raid_id").getAsString() : "")
                    && player != null && !player.hasPermissions(2);
            completed = active && flag(OBSERVATION,"placement_verified");
            OBSERVATION.addProperty("usable_native_battle",active); OBSERVATION.addProperty("completed",completed);
            if (active) OBSERVATION.addProperty("battle_id",raid.get("battle_id").getAsString());
            if (level.getServer().getTickCount()%20 == 0 || completed) persist();
        }
        OBSERVATION.addProperty("native_calls",calls); OBSERVATION.addProperty("native_returns",returns);
        raid.add("manual_spawn",OBSERVATION.deepCopy()); return raid;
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
            JsonObject report=AdventureEvidence.provenance("Passive native command and bounded volume observations; no spawn or neighbor state is injected");
            report.add("observation",OBSERVATION.deepCopy()); AdventureEvidence.write("server-manual-spawn.json",report);
        } catch(Exception failure) { throw new IllegalStateException(failure); }
    }
    public static boolean completed() { return completed; }
    private static boolean flag(JsonObject o,String k) { return o.has(k) && o.get(k).getAsBoolean(); }
    private static void require(boolean condition,String message) { AdventureEvidence.require(condition,message); }
}
