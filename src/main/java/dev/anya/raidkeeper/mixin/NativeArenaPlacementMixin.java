package dev.anya.raidkeeper.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.necro.raid.dens.common.data.dimension.RaidRegion;
import dev.anya.raidkeeper.server.KeeperProtection;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = RaidRegion.class, remap = false)
public abstract class NativeArenaPlacementMixin {
    @WrapMethod(method = "placeStructure")
    private void raidkeeper$nativeArenaPlacement(ServerLevel level, Operation<Void> original) {
        KeeperProtection.nativeArenaPlacement(level, () -> original.call(level));
    }
}
