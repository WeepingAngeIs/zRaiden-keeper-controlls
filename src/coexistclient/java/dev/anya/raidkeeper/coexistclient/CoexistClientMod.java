package dev.anya.raidkeeper.coexistclient;

import dev.anya.raidkeeper.coexist.CoexistEvidence;
import net.neoforged.fml.common.Mod;

@Mod(CoexistClientMod.ID)
public final class CoexistClientMod {
    public static final String ID = "raidkeeper_coexistclient";
    public CoexistClientMod() { CoexistEvidence.requireHosted(); }
}
