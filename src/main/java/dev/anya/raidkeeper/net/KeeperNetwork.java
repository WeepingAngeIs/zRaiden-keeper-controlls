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

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class KeeperNetwork {
    private static final Map<UUID, RequestState> REQUESTS = new ConcurrentHashMap<>();
    private static final long OPEN_INTERVAL_NANOS = 500_000_000L;
    private static final long SAVE_INTERVAL_NANOS = 250_000_000L;
    private static final int MAX_UPDATE_BYTES = 30_000;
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
            if (context.player() instanceof ServerPlayer player) open(player, true);
        });
        registrar.playToServer(UpdatePayload.TYPE, UpdatePayload.CODEC, (payload, context) -> {
            if (!(context.player() instanceof ServerPlayer player) || !checkPermission(player)) return;
            if (!allowRequest(player, false)) {
                reject(player, rememberedRevision(player), "Please wait a moment before saving again. Your draft was kept.");
                return;
            }
            String expectedRevision = null;
            try {
                validateUpdateSize(payload.json);
                JsonObject json = JsonParser.parseString(payload.json).getAsJsonObject();
                if (!json.has("revision") || !json.get("revision").isJsonPrimitive()
                        || !json.getAsJsonPrimitive("revision").isString()) {
                    throw new IllegalArgumentException("A current settings revision string is required. Reload before saving.");
                }
                expectedRevision = KeeperService.validateRevision(json.get("revision").getAsString());
                KeeperService.apply(player.server, KeeperValues.fromJson(json), expectedRevision);
                RaidKeeper.LOG.info("Raid Den Keeper controls saved by {} ({}).", player.getGameProfile().getName(), player.getUUID());
                sendSnapshot(player, "Saved. Generation changes apply to future chunks; existing raids remain available.", false);
            } catch (Exception failure) {
                reject(player, expectedRevision == null ? rememberedRevision(player) : expectedRevision, safeMessage(failure));
            }
        });
        registrar.playToClient(SnapshotPayload.TYPE, SnapshotPayload.CODEC,
                (payload, context) -> KeeperClient.acceptSnapshot(payload.json));
    }

    public static boolean checkPermission(ServerPlayer player) {
        if (KeeperService.authorized(player)) return true;
        String message = "Raid Den Keeper settings require server operator level 2.";
        player.sendSystemMessage(Component.literal(message));
        // Revocation must also release a pending client form; this contains no configuration data.
        lightweightError(player, rememberedRevision(player), message);
        return false;
    }

    private static boolean allowRequest(ServerPlayer player, boolean opening) {
        long now = System.nanoTime();
        return requestState(player, now).allow(now, opening);
    }

    public static void open(ServerPlayer player) {
        open(player, false);
    }

    private static void open(ServerPlayer player, boolean clientRefresh) {
        if (!checkPermission(player)) return;
        if (!allowRequest(player, true)) {
            String message = "Please wait a moment before reopening raid settings. Your draft was kept.";
            if (clientRefresh) reject(player, rememberedRevision(player), message);
            else player.sendSystemMessage(Component.literal(message));
            return;
        }
        sendSnapshot(player, "Editing the server's current Raid Dens settings.", false);
    }

    public static void sendSnapshot(ServerPlayer player, String status, boolean error) {
        if (!KeeperService.authorized(player)) return;
        if (!player.connection.hasChannel(SnapshotPayload.TYPE)) {
            player.sendSystemMessage(Component.literal("Install Raid Den Keeper Controls on your client to use its settings screen."));
            return;
        }
        try {
            JsonObject snapshot = KeeperService.snapshot(player.server, status, error);
            PacketDistributor.sendToPlayer(player, new SnapshotPayload(snapshot.toString()));
            requestState(player, System.nanoTime()).lastSnapshotRevision = snapshot.get("revision").getAsString();
        } catch (Exception failure) {
            RaidKeeper.LOG.warn("Could not open raid settings", failure);
            // A failed refresh after Save must not leave the client form permanently pending.
            String message = status.startsWith("Saved.")
                    ? "Settings were saved, but the screen could not refresh. " + safeMessage(failure)
                    : "Could not refresh raid settings. " + safeMessage(failure);
            reject(player, rememberedRevision(player), message);
        }
    }

    /** Configuration-free feedback works even when no prior snapshot revision is cached. */
    private static boolean lightweightError(ServerPlayer player, String revision, String message) {
        if (!player.connection.hasChannel(SnapshotPayload.TYPE)) return false;
        try {
            JsonObject feedback = new JsonObject();
            if (revision != null) feedback.addProperty("revision", KeeperService.validateRevision(revision));
            feedback.addProperty("error", true);
            feedback.addProperty("status", boundedMessage(message));
            PacketDistributor.sendToPlayer(player, new SnapshotPayload(feedback.toString()));
            return true;
        } catch (RuntimeException failure) {
            RaidKeeper.LOG.debug("Could not send raid settings feedback", failure);
            return false;
        }
    }

    private static void reject(ServerPlayer player, String revision, String message) {
        if (!lightweightError(player, revision, message)) {
            player.sendSystemMessage(Component.literal(boundedMessage(message)));
        }
    }

    private static String rememberedRevision(ServerPlayer player) {
        RequestState state = REQUESTS.get(player.getUUID());
        return state == null ? null : state.lastSnapshotRevision;
    }

    private static RequestState requestState(ServerPlayer player, long now) {
        if (REQUESTS.size() > 1024) {
            REQUESTS.entrySet().removeIf(entry -> now - entry.getValue().lastSeen > 60_000_000_000L);
        }
        RequestState state = REQUESTS.computeIfAbsent(player.getUUID(), ignored -> new RequestState(now));
        state.lastSeen = now;
        return state;
    }

    private static final class RequestState {
        private Long lastOpen;
        private Long lastSave;
        private volatile long lastSeen;
        private volatile String lastSnapshotRevision;

        private RequestState(long now) { lastSeen = now; }

        private synchronized boolean allow(long now, boolean opening) {
            Long previous = opening ? lastOpen : lastSave;
            long interval = opening ? OPEN_INTERVAL_NANOS : SAVE_INTERVAL_NANOS;
            if (previous != null && now - previous < interval) return false;
            // Rejected requests do not extend the cooldown, and opening does not delay the first save.
            if (opening) lastOpen = now;
            else lastSave = now;
            return true;
        }
    }

    private static String safeMessage(Exception failure) {
        String message = failure.getMessage();
        if (message == null || message.isBlank()) return "Could not save raid settings. Check the server log.";
        return boundedMessage(message);
    }

    private static String boundedMessage(String message) {
        return message.substring(0, Math.min(message.length(), 400));
    }

    private static void validateUpdateSize(String json) {
        if (json == null || json.length() > MAX_UPDATE_BYTES
                || json.getBytes(StandardCharsets.UTF_8).length > MAX_UPDATE_BYTES) {
            throw new IllegalArgumentException("Settings are too large to send.");
        }
    }

    public static void requestOpen() { PacketDistributor.sendToServer(new OpenPayload()); }
    public static void submit(String json) {
        validateUpdateSize(json);
        PacketDistributor.sendToServer(new UpdatePayload(json));
    }
}
