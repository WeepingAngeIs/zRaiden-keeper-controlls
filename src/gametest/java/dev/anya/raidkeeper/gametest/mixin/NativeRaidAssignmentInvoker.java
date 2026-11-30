package dev.anya.raidkeeper.gametest.mixin;

import com.necro.raid.dens.common.blocks.entity.RaidCrystalBlockEntity;
import com.necro.raid.dens.common.data.raid.RaidBoss;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Fixture-only access to Raid Dens 0.14.2's native assignment method. Its real
 * SET_RAID/RAID_DEN_SPAWN events and state updates run before ordinary crystal
 * interaction hosts the raid. This class is excluded from the product JAR.
 */
@Mixin(value = RaidCrystalBlockEntity.class, remap = false)
public interface NativeRaidAssignmentInvoker {
    @Invoker("generateRaid")
    void raidkeeper_tests$generateRaid(RaidBoss boss, Level level, BlockPos pos, BlockState state);
}
