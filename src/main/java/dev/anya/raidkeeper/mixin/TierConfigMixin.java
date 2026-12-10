package dev.anya.raidkeeper.mixin;

import com.necro.raid.dens.common.config.RaidConfig;
import com.necro.raid.dens.common.data.raid.RaidTier;
import dev.anya.raidkeeper.server.KeeperService;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = RaidTier.class, remap = false)
public abstract class TierConfigMixin {
    @Redirect(method = "getWeightedRandom(Lnet/minecraft/util/RandomSource;Ljava/lang/String;Ljava/util/List;)Lcom/necro/raid/dens/common/data/raid/RaidTier;",
            at = @At(value = "FIELD", target = "Lcom/necro/raid/dens/common/CobblemonRaidDens;CONFIG:Lcom/necro/raid/dens/common/config/RaidConfig;"),
            require = 1, allow = 1)
    private static RaidConfig raidkeeper$weightedConfig() { return KeeperService.configuration(); }

    @Redirect(method = "getWeight(Lnet/minecraft/world/level/Level;)D",
            at = @At(value = "FIELD", target = "Lcom/necro/raid/dens/common/CobblemonRaidDens;CONFIG:Lcom/necro/raid/dens/common/config/RaidConfig;"),
            require = 1, allow = 1)
    private RaidConfig raidkeeper$individualWeightConfig() { return KeeperService.configuration(); }
}
