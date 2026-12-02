package dev.anya.raidkeeper.coexistserver.mixin;

import dev.anya.raidkeeper.coexistserver.CoexistServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Passive observation at the native event handler call sites, before its actual invocations. */
@Mixin(targets = "tschipp.carryon.events.CommonEvents", remap = false)
public abstract class CarryEntryObserver {
    @Inject(method = "onBlockClick", at = @At(value = "INVOKE", target = "Ltschipp/carryon/common/carry/PickupHandler;tryPickUpBlock(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/Level;Ljava/util/function/BiFunction;)Z"))
    private static void pickup(PlayerInteractEvent.RightClickBlock event, CallbackInfo ci) {
        if (event.getEntity() instanceof ServerPlayer player) CoexistServer.pickupEntry(player, event.getPos());
    }
    @Inject(method = "onBlockClick", at = @At(value = "INVOKE", target = "Ltschipp/carryon/common/carry/PlacementHandler;tryPlaceBlock(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Ljava/util/function/BiFunction;)Z"))
    private static void place(PlayerInteractEvent.RightClickBlock event, CallbackInfo ci) {
        if (event.getEntity() instanceof ServerPlayer player) CoexistServer.placementEntry(player, event.getPos());
    }
}
