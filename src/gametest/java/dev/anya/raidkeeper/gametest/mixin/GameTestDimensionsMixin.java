package dev.anya.raidkeeper.gametest.mixin;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.WorldLoader;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldDimensions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Test harness only: vanilla otherwise discards the already-loaded custom dimension registry. */
@Mixin(GameTestServer.class)
public abstract class GameTestDimensionsMixin {
    @Redirect(method = "lambda$create$1", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/WorldDimensions;bake(Lnet/minecraft/core/Registry;)Lnet/minecraft/world/level/levelgen/WorldDimensions$Complete;"))
    private static WorldDimensions.Complete raidkeeper$preserveLoadedDimensions(WorldDimensions flatPreset,
            Registry<LevelStem> ignoredEmptyRegistry, LevelSettings settings, WorldLoader.DataLoadContext context) {
        // The flat preset supplies vanilla dimensions; real mod/test stems retain their actual generators.
        return flatPreset.bake(context.datapackDimensions().registryOrThrow(Registries.LEVEL_STEM));
    }
}
