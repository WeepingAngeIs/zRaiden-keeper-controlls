package dev.anya.raidkeeper.mixin;

import dev.anya.raidkeeper.server.KeeperProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunk.class)
public abstract class ProtectedChunkMixin {
    @Inject(method = "setBlockState", at = @At("HEAD"), cancellable = true)
    private void raidkeeper$protectRemoval(BlockPos pos, BlockState replacement, boolean moving,
                                           CallbackInfoReturnable<BlockState> cir) {
        LevelChunk chunk = (LevelChunk) (Object) this;
        if (!(chunk.getLevel() instanceof ServerLevel level)) return;
        BlockState previous = chunk.getBlockState(pos);
        // Native den state changes and boss/reset updates remain possible.
        if (previous.getBlock() != replacement.getBlock()
                && KeeperProtection.isProtected(level, pos, previous)) cir.setReturnValue(null);
    }
}
