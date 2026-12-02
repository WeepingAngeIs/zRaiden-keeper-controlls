package dev.anya.raidkeeper.livetest.mixin;

import com.necro.raid.dens.common.blocks.entity.RaidCrystalBlockEntity;
import com.necro.raid.dens.common.data.raid.RaidBoss;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Disposable fixture assignment only; hosting and every battle action use the connected client. */
@Mixin(value = RaidCrystalBlockEntity.class, remap = false)
public interface LiveRaidAssignmentInvoker {
    @Invoker("generateRaid")
    void raidkeeper_livetest$generateRaid(RaidBoss boss, Level level, BlockPos pos, BlockState state);
}
