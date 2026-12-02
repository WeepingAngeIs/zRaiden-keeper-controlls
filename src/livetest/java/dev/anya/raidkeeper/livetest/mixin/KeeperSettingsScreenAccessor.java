package dev.anya.raidkeeper.livetest.mixin;

import com.google.gson.JsonObject;
import dev.anya.raidkeeper.client.KeeperSettingsScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Test-only observation. All edits still enter through the rendered screen's input callbacks. */
@Mixin(value = KeeperSettingsScreen.class, remap = false)
public interface KeeperSettingsScreenAccessor {
    @Accessor("revision") String raidkeeperLive$revision();
    @Accessor("originalRates") JsonObject raidkeeperLive$originalRates();
    @Accessor("originalWeights") JsonObject raidkeeperLive$originalWeights();
    @Accessor("enableSpawning") boolean raidkeeperLive$enableSpawning();
    @Accessor("canBreak") boolean raidkeeperLive$canBreak();
    @Accessor("pending") boolean raidkeeperLive$pending();
    @Accessor("error") boolean raidkeeperLive$error();
    @Accessor("status") String raidkeeperLive$status();
}
