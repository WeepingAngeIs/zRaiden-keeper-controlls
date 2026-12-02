package dev.anya.raidkeeper.adventureserver.mixin;

import com.necro.raid.dens.common.network.packets.LeaveRaidPacket;
import dev.anya.raidkeeper.adventure.AdventureEvidence;
import dev.anya.raidkeeper.adventureserver.AdventureExit;
import dev.anya.raidkeeper.adventureserver.AdventureDefeat;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Passive evidence of the real native client entry point; never cancels or changes it. */
@Mixin(LeaveRaidPacket.class)
public abstract class NativeLeaveObserver {
    @Inject(method="handleServer", at=@At("HEAD"))
    private void before(ServerPlayer player, CallbackInfo ci) {
        if (AdventureEvidence.exitPath()) AdventureExit.leave(player, false);
        else if (AdventureEvidence.defeatPath()) AdventureDefeat.leave(player, false);
    }
    @Inject(method="handleServer", at=@At("RETURN"))
    private void after(ServerPlayer player, CallbackInfo ci) {
        if (AdventureEvidence.exitPath()) AdventureExit.leave(player, true);
        else if (AdventureEvidence.defeatPath()) AdventureDefeat.leave(player, true);
    }
}
