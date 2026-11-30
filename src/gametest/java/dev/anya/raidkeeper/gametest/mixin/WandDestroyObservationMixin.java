package dev.anya.raidkeeper.gametest.mixin;

import dev.anya.raidkeeper.gametest.WandDestroyObservation;
import net.minecraft.core.BlockPos;
import net.nicguzzo.wands.wand.Wand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Observe the first native operation after the air check and before either award route. */
@Mixin(targets = "net.nicguzzo.wands.wand.Wand", remap = false, priority = 500)
public abstract class WandDestroyObservationMixin {
    @Inject(method = "destroyBlock(Lnet/minecraft/core/BlockPos;Z)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getFluidState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/material/FluidState;"),
            require = 1)
    private void raidkeeper_tests$observeBeforeDrops(BlockPos pos, boolean dropItems, CallbackInfoReturnable<Boolean> cir) {
        WandDestroyObservation.entered((Wand) (Object) this, pos);
    }
}
