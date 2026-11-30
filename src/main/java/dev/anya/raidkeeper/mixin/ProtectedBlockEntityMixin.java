package dev.anya.raidkeeper.mixin;

import dev.anya.raidkeeper.server.KeeperProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Level.class)
public abstract class ProtectedBlockEntityMixin {
    // Deny before vanilla/mod callers emit drops; a later setBlockState denial would be too late.
    @Inject(method = "destroyBlock(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/entity/Entity;I)Z",
            at = @At("HEAD"), cancellable = true)
    private void raidkeeper$beforeDrops(BlockPos pos, boolean drop, Entity entity, int recursion,
                                       CallbackInfoReturnable<Boolean> cir) {
        Level level = (Level) (Object) this;
        if (!level.isClientSide() && KeeperProtection.isProtected(level, pos, level.getBlockState(pos))) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "removeBlockEntity", at = @At("HEAD"), cancellable = true)
    private void raidkeeper$protectBlockEntity(BlockPos pos, CallbackInfo ci) {
        Level level = (Level) (Object) this;
        if (!level.isClientSide() && KeeperProtection.isProtected(level, pos, level.getBlockState(pos))) ci.cancel();
    }
}
