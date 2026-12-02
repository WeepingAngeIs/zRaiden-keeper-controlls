package dev.anya.raidkeeper.uitest.mixin;

import dev.anya.raidkeeper.client.KeeperClient;
import dev.anya.raidkeeper.uitest.UiSettingsClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Records a payload already delivered by the real connection, without changing its handling. */
@Mixin(value = KeeperClient.class, remap = false)
public abstract class KeeperSnapshotObserverMixin {
    @Inject(method = "acceptSnapshot", at = @At("HEAD"))
    private static void raidkeeperUi$observe(String json, CallbackInfo callback) {
        UiSettingsClient.observeSnapshot(json);
    }
}
