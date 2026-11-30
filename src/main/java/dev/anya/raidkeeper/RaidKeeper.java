package dev.anya.raidkeeper;

import dev.anya.raidkeeper.net.KeeperNetwork;
import dev.anya.raidkeeper.server.KeeperCommands;
import dev.anya.raidkeeper.server.KeeperProtection;
import dev.anya.raidkeeper.server.KeeperService;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(RaidKeeper.ID)
public final class RaidKeeper {
    public static final String ID = "raidkeeper";
    public static final Logger LOG = LoggerFactory.getLogger(ID);

    public RaidKeeper(IEventBus bus) {
        bus.addListener(KeeperNetwork::register);
        NeoForge.EVENT_BUS.addListener(KeeperCommands::register);
        NeoForge.EVENT_BUS.addListener(KeeperProtection::breakBlock);
        NeoForge.EVENT_BUS.addListener(KeeperProtection::explosion);
        NeoForge.EVENT_BUS.addListener(KeeperProtection::piston);
        NeoForge.EVENT_BUS.addListener((ServerAboutToStartEvent event) -> KeeperService.start());
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> KeeperService.stop());
    }
}
