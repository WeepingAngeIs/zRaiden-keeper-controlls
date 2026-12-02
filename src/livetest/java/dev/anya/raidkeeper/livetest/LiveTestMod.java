package dev.anya.raidkeeper.livetest;

import net.neoforged.fml.common.Mod;

/** Hosted verification source set only; never included in the product archive. */
@Mod(LiveTestMod.ID)
public final class LiveTestMod {
    public static final String ID = "raidkeeper_livetest";

    public LiveTestMod() {
        LiveEvidence.requireHosted();
    }
}
