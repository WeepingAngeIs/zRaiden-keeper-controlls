package dev.anya.raidkeeper.mixin;

import dev.anya.raidkeeper.server.KeeperProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Building Wands 2.14 awards drops before attempting removal; reject before those side effects. */
@Pseudo
@Mixin(targets = "net.nicguzzo.wands.wand.Wand", remap = false)
public abstract class BuildingWandsDestroyMixin {
    @Shadow public Level level;

    @Inject(method = "destroyBlock(Lnet/minecraft/core/BlockPos;Z)Z", at = @At("HEAD"), cancellable = true)
    private void raidkeeper$beforeWandDrops(BlockPos pos, boolean dropItems, CallbackInfoReturnable<Boolean> cir) {
        if (level != null && !level.isClientSide()
                && KeeperProtection.isProtected(level, pos, level.getBlockState(pos))) {
            cir.setReturnValue(false);
        }
    }

    /** Same-block replacement can otherwise call setPlacedBy and reset a protected den. */
    @Inject(method = "place_block(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z",
            at = @At("HEAD"), cancellable = true)
    private void raidkeeper$beforeWandPlacement(BlockPos pos, BlockState replacement, CallbackInfoReturnable<Boolean> cir) {
        if (level != null && !level.isClientSide()
                && KeeperProtection.isProtected(level, pos, level.getBlockState(pos))) {
            cir.setReturnValue(false);
        }
    }
}
