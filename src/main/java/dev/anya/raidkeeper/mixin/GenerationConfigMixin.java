package dev.anya.raidkeeper.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.necro.raid.dens.common.config.RaidConfig;
import com.necro.raid.dens.common.worldgen.RaidCrystalSpawner;
import dev.anya.raidkeeper.server.KeeperService;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The two native feature variants share this policy check and keep their own position finders. */
@Mixin(value = RaidCrystalSpawner.class, remap = false)
public abstract class GenerationConfigMixin {
    @ModifyExpressionValue(
            method = "spawn(Lnet/minecraft/world/level/ServerLevelAccessor;Lnet/minecraft/core/BlockPos;Ljava/util/function/BiFunction;)Z",
            at = @At(value = "FIELD", target = "Lcom/necro/raid/dens/common/CobblemonRaidDens;CONFIG:Lcom/necro/raid/dens/common/config/RaidConfig;"),
            require = 2, allow = 2)
    private static RaidConfig raidkeeper$publishedConfig(RaidConfig original, @Share("policy") LocalRef<RaidConfig> policy) {
        // A concurrent Save must not split the enable and rate reads within one spawn attempt.
        if (policy.get() == null) policy.set(KeeperService.configuration());
        return policy.get();
    }
}
