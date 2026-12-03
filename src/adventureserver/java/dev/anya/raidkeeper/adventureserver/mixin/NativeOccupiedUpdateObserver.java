package dev.anya.raidkeeper.adventureserver.mixin;

import com.mojang.brigadier.context.CommandContext;
import com.necro.raid.dens.common.commands.RaidDenCommands;
import com.necro.raid.dens.common.blocks.entity.RaidCrystalBlockEntity;
import com.necro.raid.dens.common.data.raid.RaidCycleMode;
import dev.anya.raidkeeper.adventureserver.AdventureOccupiedUpdate;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Passive native command and existing-den branch observations; no cancellation. */
@Mixin(RaidDenCommands.class)
public abstract class NativeOccupiedUpdateObserver {
    private static final String UPDATE_ENTRY = "createRaidDen(Lcom/mojang/brigadier/context/CommandContext;Lnet/minecraft/core/BlockPos;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/resources/ResourceLocation;Lcom/necro/raid/dens/common/data/raid/RaidCycleMode;Z)I";
    @Inject(method=UPDATE_ENTRY,at=@At("HEAD"))
    private static void before(CommandContext<CommandSourceStack> context,BlockPos pos,ServerLevel level,
                               ResourceLocation boss,RaidCycleMode mode,boolean canReset,CallbackInfoReturnable<Integer> ci) {
        AdventureOccupiedUpdate.enter(context,pos,level,boss,mode,canReset);
    }
    @Inject(method=UPDATE_ENTRY,at=@At("RETURN"))
    private static void after(CommandContext<CommandSourceStack> context,BlockPos pos,ServerLevel level,
                              ResourceLocation boss,RaidCycleMode mode,boolean canReset,CallbackInfoReturnable<Integer> ci) {
        AdventureOccupiedUpdate.returned(ci.getReturnValue());
    }
    @Inject(method="createRaidDenFromExisting",at=@At("HEAD"))
    private static void occupied(Level level,RaidCrystalBlockEntity entity,BlockPos pos,ResourceLocation boss,
                                 RaidCycleMode mode,boolean canReset,CallbackInfoReturnable<Integer> ci) {
        AdventureOccupiedUpdate.existingBranch(entity,pos,boss,mode,canReset);
    }
}
