package dev.anya.raidkeeper.uitest.mixin;

import com.google.gson.JsonObject;
import dev.anya.raidkeeper.client.KeeperSettingsScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Test-only observation. All edits still enter through the rendered screen's input callbacks. */
@Mixin(value = KeeperSettingsScreen.class, remap = false)
public interface KeeperSettingsScreenAccessor {
    @Accessor("left") int raidkeeperUi$left();
    @Accessor("right") int raidkeeperUi$right();
    @Accessor("top") int raidkeeperUi$top();
    @Accessor("bottom") int raidkeeperUi$bottom();
    @Accessor("panelTop") int raidkeeperUi$panelTop();
    @Accessor("panelBottom") int raidkeeperUi$panelBottom();
    @Accessor("scroll") double raidkeeperUi$scroll();
    @Accessor("revision") String raidkeeperUi$revision();
    @Accessor("originalRates") JsonObject raidkeeperUi$originalRates();
    @Accessor("originalWeights") JsonObject raidkeeperUi$originalWeights();
    @Accessor("enableSpawning") boolean raidkeeperUi$enableSpawning();
    @Accessor("canBreak") boolean raidkeeperUi$canBreak();
    @Accessor("pending") boolean raidkeeperUi$pending();
    @Accessor("error") boolean raidkeeperUi$error();
    @Accessor("status") String raidkeeperUi$status();
}
