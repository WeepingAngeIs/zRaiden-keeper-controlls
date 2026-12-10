package dev.anya.raidkeeper.uitest;

import com.google.gson.JsonObject;
import com.necro.raid.dens.common.blocks.block.RaidCrystalBlock;
import com.necro.raid.dens.common.blocks.entity.RaidCrystalBlockEntity;
import com.necro.raid.dens.common.data.dimension.RaidRegion;
import com.necro.raid.dens.common.data.raid.RaidCycleMode;
import com.necro.raid.dens.common.data.raid.RaidTier;
import com.necro.raid.dens.common.worldgen.RaidCrystalSpawner;
import dev.anya.raidkeeper.server.KeeperProtection;
import dev.anya.raidkeeper.server.KeeperService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Map;

import static dev.anya.raidkeeper.uitest.UiEvidence.require;

/** Independent native observations. Only the real operator enters the placement command. */
final class Provider0145 {
    static final BlockPos TARGET = new BlockPos(0, 200, 9);
    static final String COMMAND = "crd dens 0 200 9 boss cobblemonraiddens:magikarp NONE false";
    private static final Map<BlockPos, BlockState> NEIGHBORS = new HashMap<>();

    static void before(ServerLevel level) {
        // Resolve the transformed class with the required tick injections, without starting a battle.
        require(RaidRegion.class.getDeclaredMethods().length > 0, "Native arena class not linked");
        require(!KeeperService.configuration().enable_spawning
                        && KeeperService.configuration().dimension_spawn_rate.get("minecraft:overworld") == 1
                        && level.isEmptyBlock(TARGET) && level.getBlockEntity(TARGET) == null
                        && level.getBlockState(TARGET.below()).isFaceSturdy(level, TARGET.below(), net.minecraft.core.Direction.UP),
                "Unexpected starting controls or platform");
        require(!RaidCrystalSpawner.spawn(level, TARGET) && level.isEmptyBlock(TARGET), "Disabled native spawn placed a den");
        require(RaidTier.TIER_TWO.getWeight(level) == 1 && RaidTier.TIER_ONE.getWeight(level) == 0
                        && RaidTier.getWeightedRandom(RandomSource.create(12345L), level) == RaidTier.TIER_TWO
                        && RaidTier.TIER_ONE.getWeight(level.getServer().getLevel(Level.END)) == 9,
                "Native 0.14.5 tier override or absent-dimension defaults differ");
        for (BlockPos pos : BlockPos.betweenClosed(TARGET.offset(-1,-1,-1), TARGET.offset(1,1,1))) {
            if (TARGET.equals(pos)) continue;
            require(level.getBlockEntity(pos)==null && !KeeperProtection.isDen(level.getBlockState(pos)), "Unexpected neighbor");
            NEIGHBORS.put(pos.immutable(), level.getBlockState(pos));
        }
    }

    static boolean clientReady(Level level) {
        BlockState state = level.getBlockState(TARGET);
        return state.getBlock() instanceof RaidCrystalBlock && state.getValue(RaidCrystalBlock.ACTIVE)
                && state.getValue(RaidCrystalBlock.RAID_TIER) == RaidTier.TIER_TWO
                && level.getBlockEntity(TARGET) instanceof RaidCrystalBlockEntity;
    }

    static JsonObject observe(ServerLevel level) {
        require(clientReady(level), "Missing native crystal or block entity");
        RaidCrystalBlockEntity den = (RaidCrystalBlockEntity) level.getBlockEntity(TARGET);
        BlockState state = level.getBlockState(TARGET);
        require(den.isActive(state) && den.getRaidBoss()!=null && den.getUuid()!=null
                        && "cobblemonraiddens:magikarp".equals(String.valueOf(den.getRaidBossLocation()))
                        && !state.getValue(RaidCrystalBlock.IS_ADVENTURE) && !state.getValue(RaidCrystalBlock.CAN_RESET)
                        && state.getValue(RaidCrystalBlock.CYCLE_MODE)==RaidCycleMode.NONE && !den.isInProgress()
                        && KeeperProtection.isProtected(level, TARGET, state), "Native den state or protection differs");
        require(NEIGHBORS.size()==26, "Missing neighbor baseline");
        NEIGHBORS.forEach((pos, prior) -> require(level.getBlockState(pos).equals(prior)
                && level.getBlockEntity(pos)==null, "Adjacent change at "+pos));
        JsonObject result = new JsonObject();
        result.addProperty("command", "/"+COMMAND);
        result.addProperty("boss", den.getRaidBossLocation().toString());
        result.addProperty("den_id", den.getUuid().toString());
        result.addProperty("state", state.toString());
        result.addProperty("active", true);
        result.addProperty("keeper_protected", true);
        result.addProperty("unchanged_neighbors", NEIGHBORS.size());
        result.addProperty("dens_in_3x3x3", 1);
        return result;
    }

    private Provider0145() {}
}
