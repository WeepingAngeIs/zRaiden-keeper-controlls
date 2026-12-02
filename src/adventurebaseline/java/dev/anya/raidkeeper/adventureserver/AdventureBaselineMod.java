package dev.anya.raidkeeper.adventureserver;
import dev.anya.raidkeeper.adventure.AdventureEvidence;
import net.neoforged.fml.common.Mod;
@Mod("raidkeeper_adventurebaseline")
public final class AdventureBaselineMod {
    public AdventureBaselineMod() { AdventureEvidence.requireHosted(); net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(AdventureServer.class); }
}
