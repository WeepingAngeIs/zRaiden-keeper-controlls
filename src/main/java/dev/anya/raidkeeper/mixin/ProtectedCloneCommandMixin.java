package dev.anya.raidkeeper.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import dev.anya.raidkeeper.server.KeeperProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.commands.CloneCommands;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.pattern.BlockInWorld;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Predicate;

/** Rejects copy-before-removal bypasses during vanilla's initial, read-only selection pass. */
@Mixin(CloneCommands.class)
public abstract class ProtectedCloneCommandMixin {
    @Unique
    private static final SimpleCommandExceptionType raidkeeper$protectedDen = new SimpleCommandExceptionType(
            Component.literal("This clone includes a protected raid den at its source or destination."));

    @WrapOperation(method = "clone", at = @At(value = "INVOKE",
            target = "Ljava/util/function/Predicate;test(Ljava/lang/Object;)Z", remap = false))
    private static boolean raidkeeper$protectClone(Predicate<?> filter, Object candidate, Operation<Boolean> original,
            @Local(ordinal = 0) ServerLevel sourceLevel, @Local(ordinal = 1) ServerLevel destinationLevel,
            @Local(ordinal = 0) BoundingBox sourceBox, @Local(ordinal = 1) BoundingBox destinationBox)
            throws CommandSyntaxException {
        // Vanilla has already checked overlap, volume and loaded regions. Preserve its mask/filter result.
        if (!original.call(filter, candidate)) return false;
        BlockInWorld source = (BlockInWorld) candidate;
        BlockPos sourcePos = source.getPos();
        BlockPos destinationPos = sourcePos.offset(destinationBox.minX() - sourceBox.minX(),
                destinationBox.minY() - sourceBox.minY(), destinationBox.minZ() - sourceBox.minZ());
        if (KeeperProtection.isProtected(sourceLevel, sourcePos, source.getState())
                || KeeperProtection.isProtected(destinationLevel, destinationPos,
                        destinationLevel.getBlockState(destinationPos))) {
            // No source clearing, destination placement or destination NBT load has happened yet.
            throw raidkeeper$protectedDen.create();
        }
        return true;
    }
}
