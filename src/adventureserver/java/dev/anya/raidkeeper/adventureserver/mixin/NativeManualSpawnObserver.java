package dev.anya.raidkeeper.adventureserver.mixin;

import com.mojang.brigadier.context.CommandContext;
import com.necro.raid.dens.common.commands.RaidDenCommands;
import com.necro.raid.dens.common.data.raid.RaidCycleMode;
import dev.anya.raidkeeper.adventureserver.AdventureManualSpawn;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Observes the existing native boss command only; never cancels or changes it. */
@Mixin(RaidDenCommands.class)
public abstract class NativeManualSpawnObserver {
    private static final String ENTRY = "createRaidDen(Lcom/mojang/brigadier/context/CommandContext;Lnet/minecraft/core/BlockPos;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/resources/ResourceLocation;Lcom/necro/raid/dens/common/data/raid/RaidCycleMode;Z)I";
    @Inject(method=ENTRY,at=@At("HEAD"))
    private static void before(CommandContext<CommandSourceStack> context, BlockPos pos, ServerLevel level,
                               ResourceLocation boss, RaidCycleMode mode, boolean canReset, CallbackInfoReturnable<Integer> ci) {
        AdventureManualSpawn.enter(context,pos,level,boss,mode,canReset);
    }
    @Inject(method=ENTRY,at=@At("RETURN"))
    private static void after(CommandContext<CommandSourceStack> context, BlockPos pos, ServerLevel level,
                              ResourceLocation boss, RaidCycleMode mode, boolean canReset, CallbackInfoReturnable<Integer> ci) {
        AdventureManualSpawn.returned(ci.getReturnValue());
    }
}
