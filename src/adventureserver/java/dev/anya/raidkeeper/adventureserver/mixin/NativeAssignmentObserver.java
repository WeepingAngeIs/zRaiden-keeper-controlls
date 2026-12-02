package dev.anya.raidkeeper.adventureserver.mixin;
import com.necro.raid.dens.common.blocks.entity.RaidCrystalBlockEntity;
import com.necro.raid.dens.common.data.raid.RaidBoss;
import dev.anya.raidkeeper.adventureserver.AdventureServer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(RaidCrystalBlockEntity.class)
public abstract class NativeAssignmentObserver {
 @Inject(method="generateRaid(Lcom/necro/raid/dens/common/data/raid/RaidBoss;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V",at=@At("RETURN"))
 private void observed(RaidBoss boss, Level level, BlockPos pos, BlockState state, CallbackInfo ci) { AdventureServer.generated(pos); }
}
