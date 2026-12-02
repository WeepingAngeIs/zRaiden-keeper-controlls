package dev.anya.raidkeeper.adventureserver.mixin;
import com.necro.raid.dens.common.raids.adventure.RaidNode;
import com.necro.raid.dens.common.raids.RaidSession;
import dev.anya.raidkeeper.adventureserver.AdventureRaid;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(RaidNode.class)
public abstract class NativeChoiceObserver {
 @Inject(method="onBossSelected",at=@At("HEAD"))
 private void observed(ServerPlayer player, ResourceLocation boss, RaidSession session, MinecraftServer server, CallbackInfo ci) { AdventureRaid.choice(player,boss,session); }
}
