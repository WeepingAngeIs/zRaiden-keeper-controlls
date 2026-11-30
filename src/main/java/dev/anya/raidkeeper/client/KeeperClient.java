package dev.anya.raidkeeper.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/** Client entry point. Networking calls this only after the server sends an authorized snapshot. */
@OnlyIn(Dist.CLIENT)
public final class KeeperClient {
    private KeeperClient() {}

    public static void acceptSnapshot(String json) {
        Minecraft.getInstance().execute(() -> {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null || minecraft.level == null) return;
            try {
                if (json == null || json.length() > 262_144) throw new IllegalArgumentException();
                JsonObject snapshot = JsonParser.parseString(json).getAsJsonObject();
                Screen current = minecraft.screen;
                if (current instanceof KeeperSettingsScreen existing && existing.keepDraftAfterError(snapshot)) return;
                Screen parent = current instanceof KeeperSettingsScreen existing ? existing.parent() : current;
                minecraft.setScreen(new KeeperSettingsScreen(snapshot, parent));
            } catch (RuntimeException failure) {
                Component message = Component.literal("Raid Den Keeper could not read the server settings. Try opening them again.");
                if (minecraft.screen instanceof KeeperSettingsScreen existing) existing.showError(message.getString());
                else minecraft.player.sendSystemMessage(message);
            }
        });
    }
}
