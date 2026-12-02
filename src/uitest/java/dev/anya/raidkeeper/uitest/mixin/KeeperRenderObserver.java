package dev.anya.raidkeeper.uitest.mixin;

import dev.anya.raidkeeper.client.KeeperSettingsScreen;
import dev.anya.raidkeeper.uitest.UiHoverObserver;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Passive observation of actual renderer inputs and native widget state. */
@Mixin(value = KeeperSettingsScreen.class, remap = false)
public abstract class KeeperRenderObserver {
    @Inject(method = "render", at = @At("TAIL"))
    private void rendered(GuiGraphics graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        UiHoverObserver.rendered((KeeperSettingsScreen) (Object) this, mouseX, mouseY);
    }
}
