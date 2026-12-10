package dev.anya.raidkeeper.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.necro.raid.dens.common.data.dimension.RaidRegion;
import dev.anya.raidkeeper.server.KeeperProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = RaidRegion.class, remap = false)
public abstract class NativeArenaPlacementMixin {
    // Only the three direct placement calls. No permission extends to the completion callback or next tick.
    @WrapOperation(method = "tick(Lnet/minecraft/server/level/ServerLevel;)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 3, allow = 3)
    private boolean raidkeeper$nativeArenaPlacement(ServerLevel level, BlockPos pos, BlockState state,
                                                    int flags, Operation<Boolean> original) {
        return KeeperProtection.nativeArenaPlacement(level, pos, () -> original.call(level, pos, state, flags));
    }
}
