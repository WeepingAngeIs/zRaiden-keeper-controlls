package dev.anya.raidkeeper.gametest.mixin;

import dev.anya.raidkeeper.gametest.GameTestProfileServices;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.Services;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Test harness only: GameTestServer normally passes NO_SERVICES with a null cache.
 * OPAC's normal ServerAboutToStart handler needs the native cache before tests run.
 */
@Mixin(GameTestServer.class)
public abstract class GameTestServicesMixin {
    @ModifyArg(method = "<init>", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/server/MinecraftServer;<init>(Ljava/lang/Thread;"
                    + "Lnet/minecraft/world/level/storage/LevelStorageSource$LevelStorageAccess;"
                    + "Lnet/minecraft/server/packs/repository/PackRepository;Lnet/minecraft/server/WorldStem;"
                    + "Ljava/net/Proxy;Lcom/mojang/datafixers/DataFixer;Lnet/minecraft/server/Services;"
                    + "Lnet/minecraft/server/level/progress/ChunkProgressListenerFactory;)V"), index = 6)
    private static Services raidkeeper$nativeProfileServices(Services original) {
        return GameTestProfileServices.supply(original);
    }
}
