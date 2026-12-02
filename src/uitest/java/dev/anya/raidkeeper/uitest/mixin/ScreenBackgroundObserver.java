package dev.anya.raidkeeper.uitest.mixin;

import dev.anya.raidkeeper.client.KeeperSettingsScreen;
import dev.anya.raidkeeper.uitest.UiSettingsClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Passive counter only. Never cancels, suppresses or replaces a render pass. */
@Mixin(Screen.class)
public abstract class ScreenBackgroundObserver {
    @Inject(method="renderBackground", at=@At("HEAD"))
    private void background(GuiGraphics graphics, int x, int y, float partialTick, CallbackInfo ci) {
        if ((Object) this instanceof KeeperSettingsScreen && Minecraft.getInstance().level != null)
            UiSettingsClient.baseBackgroundObserved();
    }
}
