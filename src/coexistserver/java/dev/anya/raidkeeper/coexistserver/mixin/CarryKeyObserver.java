package dev.anya.raidkeeper.coexistserver.mixin;

import dev.anya.raidkeeper.coexistserver.CoexistServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "tschipp.carryon.networking.serverbound.ServerboundCarryKeyPressedPacket", remap = false)
public abstract class CarryKeyObserver {
    @Shadow public abstract boolean pressed();
    @Inject(method = "handle", at = @At("RETURN"))
    private void observe(Player player, CallbackInfo ci) {
        if (player instanceof ServerPlayer connected) CoexistServer.keyPacket(connected, pressed());
    }
}
