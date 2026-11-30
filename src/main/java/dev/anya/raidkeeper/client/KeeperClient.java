package dev.anya.raidkeeper.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/** Client entry point for authorized snapshots and configuration-free error feedback. */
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
                if (!snapshot.has("enableSpawning") && snapshot.has("error")
                        && snapshot.get("error").isJsonPrimitive()
                        && snapshot.getAsJsonPrimitive("error").isBoolean()
                        && snapshot.get("error").getAsBoolean()) {
                    if (!snapshot.has("status") || !snapshot.get("status").isJsonPrimitive()
                            || !snapshot.getAsJsonPrimitive("status").isString()) throw new IllegalArgumentException();
                    if (snapshot.has("revision") && (!snapshot.get("revision").isJsonPrimitive()
                            || !snapshot.getAsJsonPrimitive("revision").isString()
                            || !snapshot.get("revision").getAsString().matches("[0-9a-f]{64}"))) {
                        throw new IllegalArgumentException();
                    }
                    String status = snapshot.get("status").getAsString();
                    status = status.isBlank() ? "The server rejected these settings."
                            : status.substring(0, Math.min(status.length(), 400));
                    // Feedback may outlive its screen or revision. Never replace settings or a draft with it.
                    if (current instanceof KeeperSettingsScreen existing) existing.showError(status);
                    else minecraft.player.sendSystemMessage(Component.literal(status));
                    return;
                }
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
