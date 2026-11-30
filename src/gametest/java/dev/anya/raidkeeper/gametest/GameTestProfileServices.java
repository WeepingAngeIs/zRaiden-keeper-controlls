package dev.anya.raidkeeper.gametest;

import com.mojang.authlib.yggdrasil.YggdrasilAuthenticationService;
import net.minecraft.server.Services;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;

/** Native service initialization for the disposable OPAC GameTest fixture only. */
public final class GameTestProfileServices {
    private static final Logger LOG = LoggerFactory.getLogger("raidkeeper-tests");

    private GameTestProfileServices() {}

    public static Services supply(Services original) {
        if (!ModList.get().isLoaded("openpartiesandclaims") || original.profileCache() != null) return original;
        if (!"true".equals(System.getenv("GITHUB_ACTIONS"))
                || System.getProperty("raidkeeper.gametest.phase") == null) {
            throw new IllegalStateException("The OPAC profile-services fixture is restricted to hosted GameTests");
        }
        Path directory = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize().resolve("raidkeeper-profile-services");
        try {
            Files.createDirectories(directory);
        } catch (IOException failure) {
            throw new IllegalStateException("Could not create disposable GameTest profile-cache directory", failure);
        }
        // GameTestServer's vanilla NO_SERVICES has a null cache. Use the same native
        // factory as a normal server, before MinecraftServer's constructor installs
        // its executor on the cache. Do not replace OPAC lookups or change auth flags.
        Services services = Services.create(new YggdrasilAuthenticationService(Proxy.NO_PROXY), directory.toFile());
        if (services.profileCache() == null) {
            throw new IllegalStateException("Native Services.create did not provide a GameProfileCache");
        }
        LOG.info("RAIDKEEPER_GAMETEST_PROFILE_SERVICES_INITIALIZED: native Services.create supplied {} before "
                        + "MinecraftServer construction for OPAC 0.33.0; cache directory {}. "
                        + "Authentication flags, player profiles, permission levels and claim policy are unchanged.",
                services.profileCache().getClass().getName(), directory);
        return services;
    }
}
