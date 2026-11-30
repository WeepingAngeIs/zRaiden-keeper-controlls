package dev.anya.raidkeeper.gametest.mixin;

import dev.anya.raidkeeper.gametest.CarryPickupObservation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.BiFunction;

/** Observe the first original body operation after Keeper's production HEAD cancellation. */
@Mixin(targets = "tschipp.carryon.common.carry.PickupHandler", remap = false, priority = 500)
public abstract class CarryPickupObservationMixin {
    @Inject(method = "tryPickUpBlock(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/Level;Ljava/util/function/BiFunction;)Z",
            at = @At(value = "INVOKE", target = "Ltschipp/carryon/common/carry/PickupHandler;isBlockInDistance(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/core/BlockPos;)Z"),
            require = 1)
    private static void raidkeeper_tests$observeOriginalBody(ServerPlayer player, BlockPos pos, Level level,
                                                            BiFunction<BlockState, BlockPos, Boolean> callback,
                                                            CallbackInfoReturnable<Boolean> cir) {
        CarryPickupObservation.entered(player, pos);
    }
}
