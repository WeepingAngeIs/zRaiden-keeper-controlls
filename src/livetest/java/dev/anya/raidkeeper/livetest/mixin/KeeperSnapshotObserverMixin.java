package dev.anya.raidkeeper.livetest.mixin;

import dev.anya.raidkeeper.client.KeeperClient;
import dev.anya.raidkeeper.livetest.LiveSettingsClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Records a payload already delivered by the real connection, without changing its handling. */
@Mixin(value = KeeperClient.class, remap = false)
public abstract class KeeperSnapshotObserverMixin {
    @Inject(method = "acceptSnapshot", at = @At("HEAD"))
    private static void raidkeeperLive$observe(String json, CallbackInfo callback) {
        LiveSettingsClient.observeSnapshot(json);
    }
}
