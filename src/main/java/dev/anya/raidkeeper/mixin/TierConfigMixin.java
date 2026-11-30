package dev.anya.raidkeeper.mixin;

import com.necro.raid.dens.common.config.RaidConfig;
import com.necro.raid.dens.common.data.raid.RaidTier;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.anya.raidkeeper.server.KeeperService;
import dev.anya.raidkeeper.server.KeeperTierCache;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = RaidTier.class, remap = false)
public abstract class TierConfigMixin {
    @Redirect(method = "updateRandom",
            at = @At(value = "FIELD", target = "Lcom/necro/raid/dens/common/CobblemonRaidDens;CONFIG:Lcom/necro/raid/dens/common/config/RaidConfig;"))
    private static RaidConfig raidkeeper$weightedConfig() { return KeeperService.configuration(); }

    @WrapMethod(method = "updateRandom")
    private static void raidkeeper$refreshCache(Operation<Void> original) {
        KeeperTierCache.runWithLock(() -> original.call());
    }

    @WrapMethod(method = "getWeightedRandom(Lnet/minecraft/util/RandomSource;Ljava/lang/String;)Lcom/necro/raid/dens/common/data/raid/RaidTier;")
    private static RaidTier raidkeeper$selectTier(RandomSource random, String dimension,
                                                 Operation<RaidTier> original) {
        // The native selector may initialize its cache; the monitor deliberately permits reentry.
        return KeeperTierCache.withLock(() -> original.call(random, dimension));
    }

    @WrapMethod(method = "getWeight")
    private double raidkeeper$readWeight(Level level, Operation<Double> original) {
        return KeeperTierCache.withLock(() -> original.call(level));
    }
}
