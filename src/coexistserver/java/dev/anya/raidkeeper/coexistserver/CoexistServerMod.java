package dev.anya.raidkeeper.coexistserver;

import dev.anya.raidkeeper.coexist.CoexistEvidence;
import net.neoforged.fml.common.Mod;

@Mod(CoexistServerMod.ID)
public final class CoexistServerMod {
    public static final String ID = "raidkeeper_coexistserver";
    public CoexistServerMod() { CoexistEvidence.requireHosted(); }
}
