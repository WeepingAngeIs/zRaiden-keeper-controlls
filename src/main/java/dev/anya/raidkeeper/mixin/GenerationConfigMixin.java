package dev.anya.raidkeeper.mixin;

import com.necro.raid.dens.common.config.RaidConfig;
import com.necro.raid.dens.common.worldgen.RaidDenFeature;
import dev.anya.raidkeeper.server.KeeperService;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The original feature still decides and performs every placement. No new feature is registered. */
@Mixin(value = RaidDenFeature.class, remap = false)
public abstract class GenerationConfigMixin {
    @Redirect(method = "place", at = @At(value = "FIELD",
            target = "Lcom/necro/raid/dens/common/CobblemonRaidDens;CONFIG:Lcom/necro/raid/dens/common/config/RaidConfig;"))
    private RaidConfig raidkeeper$publishedConfig() { return KeeperService.configuration(); }
}
