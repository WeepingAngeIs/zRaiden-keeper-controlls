package dev.anya.raidkeeper.server;

import java.util.function.Supplier;

/** Serializes access to Raid Dens 0.14.2's mutable native tier cache. */
public final class KeeperTierCache {
    private static final Object LOCK = new Object();

    private KeeperTierCache() {}

    public static void runWithLock(Runnable action) {
        synchronized (LOCK) { action.run(); }
    }

    public static <T> T withLock(Supplier<T> action) {
        synchronized (LOCK) { return action.get(); }
    }
}
