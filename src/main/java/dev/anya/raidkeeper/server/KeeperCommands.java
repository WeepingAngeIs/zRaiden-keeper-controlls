package dev.anya.raidkeeper.server;

import dev.anya.raidkeeper.net.KeeperNetwork;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

public final class KeeperCommands {
    private KeeperCommands() {}
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("raidkeeper")
                .requires(source -> source.hasPermission(2))
                .executes(context -> { KeeperNetwork.open(context.getSource().getPlayerOrException()); return 1; })
                .then(Commands.literal("open").executes(context -> {
                    KeeperNetwork.open(context.getSource().getPlayerOrException()); return 1;
                }))
                .then(Commands.literal("status").executes(context -> {
                    context.getSource().sendSuccess(() -> Component.literal(KeeperService.values().toJson().toString()), false);
                    return 1;
                }))
                .then(Commands.literal("reload").executes(context -> {
                    try {
                        KeeperService.reload(context.getSource().getServer());
                        context.getSource().sendSuccess(() -> Component.literal("Reloaded the four raid controls. Native hardness may require a client and server restart."), true);
                        return 1;
                    } catch (Exception failure) {
                        context.getSource().sendFailure(Component.literal("Raid settings were not reloaded: " + failure.getMessage()));
                        return 0;
                    }
                })));
    }
}
