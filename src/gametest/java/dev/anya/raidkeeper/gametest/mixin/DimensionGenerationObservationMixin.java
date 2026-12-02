package dev.anya.raidkeeper.gametest.mixin;

import com.necro.raid.dens.common.worldgen.RaidDenFeature;
import dev.anya.raidkeeper.gametest.DimensionGenerationObservation;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.BlockStateConfiguration;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Separate test observer. These injections cannot cancel or alter native results. */
@Mixin(value = RaidDenFeature.class, remap = false)
public abstract class DimensionGenerationObservationMixin {
    @Inject(method = "place", at = @At("HEAD"))
    private void raidkeeper$observeEntry(FeaturePlaceContext<BlockStateConfiguration> context, CallbackInfoReturnable<Boolean> cir) {
        DimensionGenerationObservation.enter(context);
    }
    @Inject(method = "place", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/WorldGenLevel;getRandom()Lnet/minecraft/util/RandomSource;", ordinal = 0))
    private void raidkeeper$observeRandomGate(FeaturePlaceContext<BlockStateConfiguration> context, CallbackInfoReturnable<Boolean> cir) {
        DimensionGenerationObservation.randomGate(context);
    }
    @Inject(method = "place", at = @At("RETURN"))
    private void raidkeeper$observeReturn(FeaturePlaceContext<BlockStateConfiguration> context, CallbackInfoReturnable<Boolean> cir) {
        DimensionGenerationObservation.returned(context, cir.getReturnValueZ());
    }
}
