package dev.anya.raidkeeper.uitest.mixin;

import dev.anya.raidkeeper.uitest.UiServerFixture;
import dev.anya.raidkeeper.net.KeeperNetwork;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Observes the real production guard result without changing it. */
@Mixin(value = KeeperNetwork.class, remap = false)
public abstract class UiPermissionObservationMixin {
    @Inject(method = "checkPermission", at = @At("RETURN"))
    private static void raidkeeper$observePermission(ServerPlayer player, CallbackInfoReturnable<Boolean> result) {
        UiServerFixture.permissionChecked(player, Boolean.TRUE.equals(result.getReturnValue()));
    }
}
