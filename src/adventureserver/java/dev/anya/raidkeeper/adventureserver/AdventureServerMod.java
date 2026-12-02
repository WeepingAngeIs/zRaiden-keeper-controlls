package dev.anya.raidkeeper.adventureserver;
import dev.anya.raidkeeper.adventure.AdventureEvidence;
import net.neoforged.fml.common.Mod;
@Mod(AdventureServerMod.ID)
public final class AdventureServerMod {
    public static final String ID = "raidkeeper_adventureserver";
    public AdventureServerMod() { AdventureEvidence.requireHosted(); net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(AdventureServer.class); }
}
