package dev.anya.raidkeeper.adventureclient;
import dev.anya.raidkeeper.adventure.AdventureEvidence;
import net.neoforged.fml.common.Mod;
@Mod(AdventureClientMod.ID)
public final class AdventureClientMod {
    public static final String ID = "raidkeeper_adventureclient";
    public AdventureClientMod() { AdventureEvidence.requireHosted(); }
}
