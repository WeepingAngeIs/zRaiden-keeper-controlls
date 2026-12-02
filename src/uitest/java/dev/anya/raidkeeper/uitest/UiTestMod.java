package dev.anya.raidkeeper.uitest;

import net.neoforged.fml.common.Mod;

/** Hosted verification source set only; never included in the product archive. */
@Mod(UiTestMod.ID)
public final class UiTestMod {
    public static final String ID = "raidkeeper_uitest";

    public UiTestMod() {
        UiEvidence.requireHosted();
    }
}
