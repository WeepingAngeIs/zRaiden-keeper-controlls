package dev.anya.raidkeeper.mixin;

import dev.anya.raidkeeper.server.KeeperProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Keep protected source positions out of the native server-owned copy buffer. */
@Pseudo
@Mixin(targets = "net.nicguzzo.wands.wand.modes.CopyMode", remap = false)
public abstract class BuildingWandsCopyMixin {
    @Redirect(method = "place_in_buffer(Lnet/nicguzzo/wands/wand/Wand;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState raidkeeper$filterProtectedSource(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        // CopyMode already skips AIR; keep its bounds, filtering and buffer lifecycle intact.
        return !level.isClientSide() && KeeperProtection.isProtected(level, pos, state)
                ? Blocks.AIR.defaultBlockState() : state;
    }
}
