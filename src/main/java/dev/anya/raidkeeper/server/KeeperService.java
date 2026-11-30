package dev.anya.raidkeeper.server;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.necro.raid.dens.common.CobblemonRaidDens;
import com.necro.raid.dens.common.config.RaidConfig;
import com.necro.raid.dens.common.blocks.ModBlocks;
import com.necro.raid.dens.common.data.raid.RaidTier;
import com.necro.raid.dens.common.util.RaidUtils;
import dev.anya.raidkeeper.RaidKeeper;
import dev.anya.raidkeeper.config.Json5Patcher;
import dev.anya.raidkeeper.config.KeeperValues;
import me.shedaniel.autoconfig.AutoConfig;
import me.shedaniel.autoconfig.ConfigHolder;
import me.shedaniel.cloth.clothconfig.shadowed.blue.endless.jankson.Jankson;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** An editor for native settings, not a second den generator. */
public final class KeeperService {
    private static final Gson GSON = new Gson();
    private static final Pattern REVISION = Pattern.compile("[0-9a-f]{64}");
    private static final ResourceKey<PlacedFeature> SURFACE = ResourceKey.create(Registries.PLACED_FEATURE,
            ResourceLocation.parse("cobblemonraiddens:raid_den_placed"));
    private static final ResourceKey<PlacedFeature> UNDERGROUND = ResourceKey.create(Registries.PLACED_FEATURE,
            ResourceLocation.parse("cobblemonraiddens:raid_den_placed_ignore_sky"));
    private static volatile RaidConfig active;
    private static volatile KeeperValues acceptedRaw;
    private static volatile boolean startupBreakable;

    private KeeperService() {}

    public static void start() {
        active = CobblemonRaidDens.CONFIG;
        // Native AutoConfig has already loaded and saved its config at this point. That startup
        // normalization can have added constructor-default map entries to the stored JSON5.
        try { acceptedRaw = parseNative(read()); }
        catch (IOException failure) {
            acceptedRaw = null;
            RaidKeeper.LOG.warn("Could not read stored raid controls; existing native settings remain active. "
                    + "A valid explicit reload is required before editing.", failure);
        }
        startupBreakable = ModBlocks.RAID_CRYSTAL_BLOCK.value().defaultDestroyTime() >= 0;
        RaidKeeper.LOG.info("Raid Den Keeper inherited the existing Raid Dens config; no preset was applied.");
    }

    public static void stop() { active = null; acceptedRaw = null; }

    /** Volatile publication is used by the existing feature and weighted selector mixins. */
    public static RaidConfig configuration() {
        RaidConfig result = active;
        return result == null ? CobblemonRaidDens.CONFIG : result;
    }

    public static boolean authorized(ServerPlayer player) { return player.hasPermissions(2); }

    /** Effective native controls, including constructor defaults retained by the native loader. */
    public static KeeperValues values() {
        return values(configuration());
    }

    /** The stored overrides last accepted at startup, apply or explicit reload, before map merging. */
    public static KeeperValues storedValues() throws IOException {
        KeeperValues result = acceptedRaw;
        if (result == null) throw new IOException("Stored raid controls are unavailable. Correct the native file and reload.");
        return result;
    }

    private static KeeperValues values(RaidConfig config) {
        Map<String, List<Double>> weights = new LinkedHashMap<>();
        config.dimension_tier_weights.forEach((id, list) -> weights.put(id,
                list == null ? null : Arrays.stream(list).boxed().toList()));
        return new KeeperValues(config.enable_spawning, config.can_break, config.dimension_spawn_rate, weights);
    }

    public static Path configPath() {
        return FMLPaths.CONFIGDIR.get().resolve("cobblemonraiddens/common.json5");
    }

    private static String read() throws IOException {
        Path path = configPath();
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) > 2_097_152) {
            throw new IOException("The existing common.json5 is missing, a link, or too large; nothing was changed.");
        }
        return Files.readString(path, StandardCharsets.UTF_8);
    }

    public static String revision() throws IOException {
        return digest(read() + "\n--active-controls--\n" + values().toJson()
                + "\n--accepted-stored-controls--\n" + storedValues().toJson());
    }

    /** Reject malformed revisions before reading or parsing the native configuration. */
    public static String validateRevision(String revision) {
        if (revision == null || !REVISION.matcher(revision).matches()) {
            throw new IllegalArgumentException("A current 64-character SHA-256 settings revision is required. Reload before saving.");
        }
        return revision;
    }

    private static String digest(String input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    private static KeeperValues parseNative(String text) throws IOException {
        try {
            // This uses the same JSON5 parser as Raid Dens without holder.load(), which resets on error.
            String json = Jankson.builder().build().load(text).toJson(false, false);
            return KeeperValues.fromNativeJson(JsonParser.parseString(json).getAsJsonObject());
        } catch (Exception failure) {
            throw new IOException("Raid settings are invalid; the previous settings remain active: "
                    + failure.getMessage(), failure);
        }
    }

    /** Called only after server authorization; also used by the separate hosted verification mod. */
    public static synchronized void apply(MinecraftServer server, KeeperValues next, String expectedRevision)
            throws IOException {
        requireServerThread(server);
        validateRevision(expectedRevision);
        if (!expectedRevision.equals(revision())) {
            throw new IllegalArgumentException("Settings changed since you opened them. Reload before saving.");
        }
        validateWorldPolicies(server, next);
        String before = read();
        if (!parseNative(before).sameStoredControls(storedValues())) {
            throw new IllegalArgumentException("The native config has unapplied changes. Run /raidkeeper reload before editing.");
        }
        String after = Json5Patcher.patch(before, next);
        if (!parseNative(after).sameStoredControls(next)) throw new IOException("Settings validation failed; nothing was changed.");
        // Finish serialization, native validation and holder lookup before touching the file.
        PreparedConfig prepared = prepare(next);
        if (!expectedRevision.equals(revision())) throw new IOException("The config changed during this save. Reload and retry.");

        Path path = configPath();
        Path backups = FMLPaths.CONFIGDIR.get().resolve("raidkeeper/backups");
        Files.createDirectories(backups);
        Path backup = backups.resolve("common-" + System.currentTimeMillis() + "-" + digest(before).substring(0, 12) + ".json5");
        Files.writeString(backup, before, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        Path pending = Files.createTempFile(path.getParent(), ".raidkeeper-", ".tmp");
        try {
            byte[] bytes = after.getBytes(StandardCharsets.UTF_8);
            try (FileChannel channel = FileChannel.open(pending, StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) channel.write(buffer);
                channel.force(true);
            }
            if (!expectedRevision.equals(revision())) throw new IOException("The config changed before commit. Reload and retry.");
            Files.move(pending, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            if (!Files.readString(path, StandardCharsets.UTF_8).equals(after)) {
                throw new IOException("Could not verify the saved config; runtime values were not changed.");
            }
        } finally { Files.deleteIfExists(pending); }
        publish(prepared);
        RaidKeeper.LOG.info("Saved Raid Den Keeper controls. Previous config retained as {}.", backup.getFileName());
    }

    /**
     * Reloads these four controls with native map-default semantics. Unlike AutoConfig startup's
     * load-then-save, this explicit reload preserves the stored file bytes, including omitted keys.
     * Validation failure leaves both the file and the accepted active controls untouched.
     */
    public static synchronized void reload(MinecraftServer server) throws IOException {
        requireServerThread(server);
        String text = read();
        KeeperValues next = parseNative(text);
        Json5Patcher.patch(text, next); // Also reject duplicate controlled keys or malformed field structure.
        validateWorldPolicies(server, next);
        publish(prepare(next));
        RaidKeeper.LOG.info("Reloaded the four Raid Den Keeper controls from the existing native file.");
    }

    private static PreparedConfig prepare(KeeperValues next) throws IOException {
        try {
            RaidConfig previous = configuration();
            KeeperValues previousValues = values(previous);
            RaidConfig defaults = new RaidConfig();
            KeeperValues effective = next.withNativeMapDefaults(values(defaults));
            RaidConfig copy = GSON.fromJson(GSON.toJson(previous), RaidConfig.class);
            copy.enable_spawning = next.enableSpawning();
            copy.can_break = next.canBreak();
            // Match the actual native loader: retain constructor HashMap defaults, then insert
            // stored entries. JSON order is not a promise about native fallback order.
            defaults.dimension_spawn_rate.putAll(next.spawnRates());
            next.tierWeights().forEach((id, list) -> defaults.dimension_tier_weights.put(id,
                    list.stream().mapToDouble(Double::doubleValue).toArray()));
            copy.dimension_spawn_rate = previousValues.spawnRates().equals(effective.spawnRates())
                    ? previous.dimension_spawn_rate : Collections.unmodifiableMap(defaults.dimension_spawn_rate);
            copy.dimension_tier_weights = previousValues.tierWeights().equals(effective.tierWeights())
                    ? previous.dimension_tier_weights : Collections.unmodifiableMap(defaults.dimension_tier_weights);
            copy.validatePostLoad();
            if (!values(copy).equals(effective)) throw new IllegalArgumentException("Prepared native controls did not match the stored edit.");
            ConfigHolder<RaidConfig> holder = AutoConfig.getConfigHolder(RaidConfig.class);
            if (holder == null) throw new IllegalStateException("The native Raid Dens configuration holder is unavailable.");
            return new PreparedConfig(copy, holder, next);
        } catch (Exception failure) {
            throw new IOException("Could not prepare raid settings; nothing was changed: " + failure.getMessage(), failure);
        }
    }

    /** The pinned upstream holder's setConfig is a plain assignment; preparation already completed. */
    private static void publish(PreparedConfig prepared) {
        KeeperTierCache.runWithLock(() -> {
            prepared.holder().setConfig(prepared.config());
            CobblemonRaidDens.CONFIG = prepared.config();
            active = prepared.config();
            // Keep the native selector and its tier-presence filtering. Readers use this same
            // reentrant monitor, so they cannot observe updateRandom's clear/repopulate window.
            RaidTier.updateRandom();
            acceptedRaw = prepared.raw();
        });
    }

    private record PreparedConfig(RaidConfig config, ConfigHolder<RaidConfig> holder, KeeperValues raw) {}

    private static void requireServerThread(MinecraftServer server) {
        if (!server.isSameThread()) throw new IllegalStateException("Settings must be changed on the server thread.");
    }

    private static void validateWorldPolicies(MinecraftServer server, KeeperValues next) {
        for (ServerLevel level : server.getAllLevels()) {
            if (RaidUtils.isRaidDimension(level)
                    && next.spawnRates().getOrDefault(level.dimension().location().toString(), 0) > 0) {
                throw new IllegalArgumentException("Natural dens cannot be enabled inside the raid battle dimension.");
            }
        }
    }

    public static JsonObject snapshot(MinecraftServer server, String status, boolean error) throws IOException {
        KeeperValues value = values();
        KeeperValues raw = storedValues();
        KeeperValues defaults = values(new RaidConfig());
        JsonObject json = raw.toJson();
        json.add("effectiveControls", value.toJson());
        json.addProperty("revision", revision());
        json.addProperty("restartRequired", value.canBreak() && !startupBreakable);
        json.addProperty("status", status);
        json.addProperty("error", error);
        JsonArray dimensions = new JsonArray();
        TreeSet<String> ids = new TreeSet<>();
        value.spawnRates().keySet().forEach(ids::add);
        value.tierWeights().keySet().forEach(ids::add);
        raw.spawnRates().keySet().forEach(ids::add);
        raw.tierWeights().keySet().forEach(ids::add);
        for (ServerLevel level : server.getAllLevels()) {
            if (!RaidUtils.isRaidDimension(level)) ids.add(level.dimension().location().toString());
        }
        for (String id : ids) {
            ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(id)));
            JsonObject row = new JsonObject();
            row.addProperty("id", id);
            row.addProperty("present", level != null);
            row.addProperty("supportedBiomeCount", level == null ? 0 : compatibleBiomes(level));
            row.addProperty("hasRate", raw.spawnRates().containsKey(id));
            row.addProperty("rate", value.spawnRates().getOrDefault(id, 0));
            row.addProperty("nativeDefaultRate", defaults.spawnRates().getOrDefault(id, 0));
            row.addProperty("weightsExplicit", raw.tierWeights().containsKey(id));
            row.add("weights", GSON.toJsonTree(value.effectiveTierWeights(id)));
            List<Double> nativeWeights = id.equals("minecraft:overworld")
                    ? defaults.effectiveTierWeights(id) : value.effectiveTierWeights("minecraft:overworld");
            row.add("nativeDefaultWeights", GSON.toJsonTree(nativeWeights));
            dimensions.add(row);
        }
        json.add("dimensions", dimensions);
        return json;
    }

    public static int compatibleBiomes(ServerLevel level) {
        int count = 0;
        for (Holder<Biome> biome : level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes()) {
            boolean found = biome.value().getGenerationSettings().features().stream()
                    .flatMap(set -> set.stream()).anyMatch(feature -> feature.is(SURFACE) || feature.is(UNDERGROUND));
            if (found) count++;
        }
        return count;
    }
}
