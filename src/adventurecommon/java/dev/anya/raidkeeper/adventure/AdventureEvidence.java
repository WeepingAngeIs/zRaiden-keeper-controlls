package dev.anya.raidkeeper.adventure;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.neoforged.fml.ModList;

import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/** Shared observation utilities only. This class has no dependency on Keeper. */
public final class AdventureEvidence {
    public static final String PLAYER = "KeeperAdventure";
    public static final String ADDRESS = "127.0.0.1:25565";
    public static final String PRODUCT_SHA = reconnectPath() || manualSpawnPath() || occupiedUpdatePath() || removalReconnectPath()
            ? "0a2ec9f7a4bf14d3b3d1490f2bdfe3850a13097bfa99e53d11ed5f35745813c1"
            : "8abc674711bde9e23cfa30077f96070dddbf9dd840705400fd209f3fb0f76a4b";
    public static final String CARRY_SHA = "d4f9576b6593db9486a89d35c1d84c31ee89141d99dbae2aa470350ab53c4e09";
    private AdventureEvidence() {}

    public static String mode() { return System.getProperty("raidkeeper.adventure.mode"); }
    public static boolean candidate() { return "candidate".equals(mode()); }
    public static boolean continuation() { return "46850491235".equals(System.getProperty("raidkeeper.adventure.manual_source_run")); }
    public static boolean exitPath() { return "active_battle_exit".equals(System.getProperty("raidkeeper.adventure.scenario")); }
    public static boolean defeatPath() { return "normal_defeat".equals(System.getProperty("raidkeeper.adventure.scenario")); }
    public static boolean reconnectPath() { return "raid_room_reconnect".equals(System.getProperty("raidkeeper.adventure.scenario")); }
    public static boolean manualSpawnPath() { return "operator_manual_spawn".equals(System.getProperty("raidkeeper.adventure.scenario")); }
    public static boolean occupiedUpdatePath() { return "operator_occupied_update".equals(System.getProperty("raidkeeper.adventure.scenario")); }
    public static boolean removalReconnectPath() { return "manual_removal_reconnect".equals(System.getProperty("raidkeeper.adventure.scenario")); }

    public static void requireHosted() {
        require("candidate".equals(mode()) || "baseline".equals(mode()), "Unknown fixture mode");
        require("true".equals(System.getenv("GITHUB_ACTIONS")) && Boolean.getBoolean("raidkeeper.adventure.enabled"),
                "Adventure fixtures are restricted to the authorized hosted workflow");
        require(ADDRESS.equals(System.getProperty("raidkeeper.adventure.address")), "Only the fixed disposable loopback endpoint is allowed");
        require(System.getProperty("raidkeeper.adventure.manual_source_run") == null || candidate() && continuation(), "Unknown manual-evidence continuation");
        require(System.getProperty("raidkeeper.adventure.scenario") == null || candidate() && continuation() && (exitPath() || defeatPath() || reconnectPath() || manualSpawnPath() || occupiedUpdatePath() || removalReconnectPath()), "Unknown scoped native scenario");
    }

    public static Path directory() throws Exception {
        requireHosted();
        String configured = System.getProperty("raidkeeper.adventure.evidence");
        require(configured != null, "Missing adventure evidence directory");
        Path path = Path.of(configured).toAbsolutePath().normalize();
        require(path.getParent().getFileName().toString().equals("adventure-evidence") && path.getFileName().toString().equals(mode()), "Unexpected evidence directory");
        Files.createDirectories(path);
        return path;
    }

    public static void write(String name, JsonObject value) throws Exception {
        require(name.matches("[a-z0-9][a-z0-9._-]*\\.json"), "Unsafe evidence name");
        Path target = directory().resolve(name), temporary = target.resolveSibling(name + ".tmp");
        Files.writeString(temporary, new GsonBuilder().setPrettyPrinting().create().toJson(value) + "\n");
        try { Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
        catch (AtomicMoveNotSupportedException ignored) { Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING); }
    }

    public static JsonObject read(String name) throws Exception {
        Path path = directory().resolve(name);
        return Files.isRegularFile(path) ? JsonParser.parseString(Files.readString(path)).getAsJsonObject() : new JsonObject();
    }

    public static String sha256(Path path) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream stream = Files.newInputStream(path)) {
            byte[] buffer = new byte[65536];
            int count;
            while ((count = stream.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    public static JsonObject provenance(String scope) {
        JsonObject value = new JsonObject();
        value.addProperty("schema_version", 1);
        value.addProperty("repository", System.getenv("GITHUB_REPOSITORY"));
        value.addProperty("run_id", System.getenv("GITHUB_RUN_ID"));
        value.addProperty("commit", System.getenv("GITHUB_SHA"));
        value.addProperty("run_url", "https://github.com/" + System.getenv("GITHUB_REPOSITORY") + "/actions/runs/" + System.getenv("GITHUB_RUN_ID"));
        value.addProperty("mode", mode());
        value.addProperty("server_product_present", candidate());
        if (candidate()) value.addProperty("server_product_sha256", PRODUCT_SHA);
        value.addProperty("client_product_present", false);
        if (continuation()) value.addProperty("manual_checks_reused_from_run", "46850491235");
        if (exitPath()) value.addProperty("scenario", "active_battle_exit");
        if (defeatPath()) value.addProperty("scenario", "normal_defeat");
        if (reconnectPath()) value.addProperty("scenario", "raid_room_reconnect");
        if (manualSpawnPath()) value.addProperty("scenario", "operator_manual_spawn");
        if (occupiedUpdatePath()) value.addProperty("scenario", "operator_occupied_update");
        if (removalReconnectPath()) value.addProperty("scenario", "manual_removal_reconnect");
        value.addProperty("scope", scope);
        return value;
    }

    /** Independently records the loader and exact public upstream archives on either side. */
    public static JsonObject upstreamIdentity() throws Exception {
        JsonObject identity = new JsonObject(), mods = new JsonObject(), java = new JsonObject();
        for (var mod : ModList.get().getMods()) {
            JsonObject item = new JsonObject();
            item.addProperty("version", mod.getVersion().toString());
            var info = ModList.get().getModFileById(mod.getModId());
            if (info != null) {
                Path path = info.getFile().getFilePath();
                item.addProperty("file", path.toString());
                if (Files.isRegularFile(path) && path.toString().endsWith(".jar")) {
                    item.addProperty("sha256", sha256(path));
                    item.addProperty("bytes", Files.size(path));
                }
            }
            mods.add(mod.getModId(), item);
        }
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("minecraft", "1.21.1"); expected.put("neoforge", "21.1.249");
        expected.put("cobblemon", "1.8.4+1.21.1"); expected.put("cobblemonraiddens", "0.14.2+1.21.1");
        expected.put("carryon", "2.2.6");
        for (var item : expected.entrySet()) require(mods.has(item.getKey())
                && item.getValue().equals(mods.getAsJsonObject(item.getKey()).get("version").getAsString()), "Wrong runtime " + item.getKey());
        require(CARRY_SHA.equals(mods.getAsJsonObject("carryon").get("sha256").getAsString()), "Wrong official Carry On archive");
        require("89306baca7b4332fc4dcc448507b45ca0133254c70f77990a63c500ed9a7b863".equals(mods.getAsJsonObject("cobblemon").get("sha256").getAsString()), "Wrong Cobblemon archive");
        require("d3926cfcd26af4a35fd1382fe0bb48de915dba87a84741c9ebe2e593a730616b".equals(mods.getAsJsonObject("cobblemonraiddens").get("sha256").getAsString()), "Wrong Raid Dens archive");
        for (String key : new String[]{"java.version", "java.runtime.version", "java.vendor", "java.vm.version", "java.vm.name", "java.specification.version", "os.name", "os.arch"}) java.addProperty(key, System.getProperty(key));
        boolean exactJava = "21.0.13.1+2-LTS".equals(System.getProperty("java.runtime.version"))
                && "21".equals(System.getProperty("java.specification.version"))
                && "Eclipse Adoptium".equals(System.getProperty("java.vendor"))
                && "Linux".equals(System.getProperty("os.name")) && "amd64".equals(System.getProperty("os.arch"));
        require(exactJava, "Wrong deployed Java runtime");
        java.addProperty("matches_deployed_runtime", exactJava);
        identity.add("loaded_mods", mods); identity.add("java", java);
        identity.addProperty("verified", true);
        return identity;
    }

    public static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
