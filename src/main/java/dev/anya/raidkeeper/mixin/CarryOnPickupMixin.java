package dev.anya.raidkeeper.mixin;

import dev.anya.raidkeeper.server.KeeperProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.BiFunction;

/** Carry On serializes before removal and ignores removal failure; deny before it creates a copy. */
@Pseudo
@Mixin(targets = "tschipp.carryon.common.carry.PickupHandler", remap = false)
public abstract class CarryOnPickupMixin {
    @Inject(method = "tryPickUpBlock(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/Level;Ljava/util/function/BiFunction;)Z",
            at = @At("HEAD"), cancellable = true)
    private static void raidkeeper$beforePickup(ServerPlayer player, BlockPos pos, Level level,
                                               BiFunction<BlockState, BlockPos, Boolean> callback,
                                               CallbackInfoReturnable<Boolean> cir) {
        if (!level.isClientSide() && KeeperProtection.isProtected(level, pos, level.getBlockState(pos))) {
            cir.setReturnValue(false);
        }
    }
}
