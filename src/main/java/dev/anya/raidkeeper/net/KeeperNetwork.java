package dev.anya.raidkeeper.net;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.anya.raidkeeper.RaidKeeper;
import dev.anya.raidkeeper.client.KeeperClient;
import dev.anya.raidkeeper.config.KeeperValues;
import dev.anya.raidkeeper.server.KeeperService;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class KeeperNetwork {
    private static final Map<UUID, Long> LAST_REQUEST = new ConcurrentHashMap<>();
    private KeeperNetwork() {}

    public record OpenPayload() implements CustomPacketPayload {
        public static final Type<OpenPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(RaidKeeper.ID, "open"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenPayload> CODEC = StreamCodec.unit(new OpenPayload());
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    public record UpdatePayload(String json) implements CustomPacketPayload {
        public static final Type<UpdatePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(RaidKeeper.ID, "update"));
        public static final StreamCodec<RegistryFriendlyByteBuf, UpdatePayload> CODEC = StreamCodec.of(
                (buf, value) -> buf.writeUtf(value.json, 30_000), buf -> new UpdatePayload(buf.readUtf(30_000)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
    public record SnapshotPayload(String json) implements CustomPacketPayload {
        public static final Type<SnapshotPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(RaidKeeper.ID, "snapshot"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SnapshotPayload> CODEC = StreamCodec.of(
                (buf, value) -> buf.writeUtf(value.json, 262_144), buf -> new SnapshotPayload(buf.readUtf(262_144)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();
        registrar.playToServer(OpenPayload.TYPE, OpenPayload.CODEC, (payload, context) -> {
            if (context.player() instanceof ServerPlayer player) open(player);
        });
        registrar.playToServer(UpdatePayload.TYPE, UpdatePayload.CODEC, (payload, context) -> {
            if (!(context.player() instanceof ServerPlayer player) || !checkPermission(player)) return;
            if (!allowRequest(player)) { sendSnapshot(player, "Please wait a moment before saving again.", true); return; }
            try {
                JsonObject json = JsonParser.parseString(payload.json).getAsJsonObject();
                if (!json.has("revision") || !json.get("revision").isJsonPrimitive()) {
                    throw new IllegalArgumentException("A current settings revision is required.");
                }
                KeeperService.apply(player.server, KeeperValues.fromJson(json), json.get("revision").getAsString());
                RaidKeeper.LOG.info("Raid Den Keeper controls saved by {} ({}).", player.getGameProfile().getName(), player.getUUID());
                sendSnapshot(player, "Saved. Generation changes apply to future chunks; existing raids remain available.", false);
            } catch (Exception failure) {
                sendSnapshot(player, safeMessage(failure), true);
            }
        });
        registrar.playToClient(SnapshotPayload.TYPE, SnapshotPayload.CODEC,
                (payload, context) -> KeeperClient.acceptSnapshot(payload.json));
    }

    public static boolean checkPermission(ServerPlayer player) {
        if (KeeperService.authorized(player)) return true;
        player.sendSystemMessage(Component.literal("Raid Den Keeper settings require server operator level 2."));
        return false;
    }

    private static boolean allowRequest(ServerPlayer player) {
        long now = System.nanoTime();
        Long previous = LAST_REQUEST.put(player.getUUID(), now);
        if (LAST_REQUEST.size() > 1024) LAST_REQUEST.entrySet().removeIf(entry -> now - entry.getValue() > 60_000_000_000L);
        return previous == null || now - previous > 250_000_000L;
    }

    public static void open(ServerPlayer player) {
        if (checkPermission(player)) sendSnapshot(player, "Editing the server's current Raid Dens settings.", false);
    }

    public static void sendSnapshot(ServerPlayer player, String status, boolean error) {
        if (!KeeperService.authorized(player)) return;
        if (!player.connection.hasChannel(SnapshotPayload.TYPE)) {
            player.sendSystemMessage(Component.literal("Install Raid Den Keeper Controls on your client to use its settings screen."));
            return;
        }
        try {
            PacketDistributor.sendToPlayer(player, new SnapshotPayload(KeeperService.snapshot(player.server, status, error).toString()));
        } catch (Exception failure) {
            RaidKeeper.LOG.warn("Could not open raid settings", failure);
            player.sendSystemMessage(Component.literal(safeMessage(failure)));
        }
    }

    private static String safeMessage(Exception failure) {
        String message = failure.getMessage();
        if (message == null || message.isBlank()) return "Could not save raid settings. Check the server log.";
        return message.substring(0, Math.min(message.length(), 400));
    }

    public static void requestOpen() { PacketDistributor.sendToServer(new OpenPayload()); }
    public static void submit(String json) {
        if (json.length() > 30_000) throw new IllegalArgumentException("Settings are too large to send.");
        PacketDistributor.sendToServer(new UpdatePayload(json));
    }
}
