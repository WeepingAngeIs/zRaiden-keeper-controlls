package dev.anya.raidkeeper.uitest;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.anya.raidkeeper.verification.PackagedRuntimeProbe;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Small independent evidence files shared by the two disposable hosted JVMs. */
public final class UiEvidence {
    public static final String PLAYER = "KeeperClient";
    public static final String ADDRESS = "127.0.0.1:25565";
    public static final String PRODUCT_SHA = System.getProperty("raidkeeper.uitest.product_sha");
    private static final String CARRY_SHA = "d4f9576b6593db9486a89d35c1d84c31ee89141d99dbae2aa470350ab53c4e09";

    private UiEvidence() {}

    public static void requireHosted() {
        require("true".equals(System.getenv("GITHUB_ACTIONS"))
                        && Boolean.getBoolean("raidkeeper.uitest.enabled"),
                "Connected fixtures may run only in the authorized hosted workflow");
        require(ADDRESS.equals(System.getProperty("raidkeeper.uitest.address")),
                "The fixture must use only its fixed loopback server");
    }

    public static Path directory() throws IOException {
        requireHosted();
        String configured = System.getProperty("raidkeeper.uitest.evidence");
        require(configured != null, "Hosted evidence directory is missing");
        Path directory = Path.of(configured).toAbsolutePath().normalize();
        require(directory.getFileName().toString().equals("ui-evidence"), "Unexpected evidence directory");
        Files.createDirectories(directory);
        return directory;
    }

    public static void write(String name, JsonObject value) throws IOException {
        require(name.matches("[a-z0-9][a-z0-9._-]*\\.json"), "Unsafe evidence filename");
        Path target = directory().resolve(name);
        Path temporary = target.resolveSibling(name + ".tmp");
        Files.writeString(temporary, new GsonBuilder().setPrettyPrinting().create().toJson(value) + "\n");
        try {
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public static JsonObject read(String name) throws IOException {
        Path target = directory().resolve(name);
        if (!Files.isRegularFile(target)) return new JsonObject();
        return JsonParser.parseString(Files.readString(target)).getAsJsonObject();
    }

    public static String sha256(Path path) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
    }

    public static JsonObject identity(String phase, Class<?>... productionClasses) throws Exception {
        JsonObject identity = PackagedRuntimeProbe.capture(phase, productionClasses);
        JsonObject product = identity.getAsJsonObject("packaged_jar");
        require(PRODUCT_SHA.equals(product.get("sha256").getAsString())
                        && "0.1.0-beta.4".equals(identity.getAsJsonObject("loaded_mods").getAsJsonObject("raidkeeper").get("version").getAsString()),
                "UI verification must load the exact hosted beta.4 archive");
        JsonObject carry = identity.getAsJsonObject("loaded_mods").getAsJsonObject("carryon");
        require(carry != null && "2.2.6".equals(carry.get("version").getAsString())
                        && CARRY_SHA.equals(carry.get("sha256").getAsString()),
                "Connected verification requires the exact verified official Carry On 2.2.6 fixture");
        return identity;
    }

    public static boolean providerPort() { return "0.14.5".equals(System.getenv("KEEPER_PROVIDER_PORT")); }

    public static boolean compactVisual() { return Boolean.getBoolean("raidkeeper.uitest.compact_visual"); }

    public static JsonObject provenance(String scope) {
        JsonObject result = new JsonObject();
        result.addProperty("schema_version", 1);
        result.addProperty("repository", System.getenv("GITHUB_REPOSITORY"));
        result.addProperty("run_id", System.getenv("GITHUB_RUN_ID"));
        result.addProperty("commit", System.getenv("GITHUB_SHA"));
        result.addProperty("run_url", "https://github.com/" + System.getenv("GITHUB_REPOSITORY")
                + "/actions/runs/" + System.getenv("GITHUB_RUN_ID"));
        result.addProperty("scenario", providerPort() ? "provider_0145" : compactVisual() ? "compact_scroll_unhovered" : "world_visible_settings");
        result.addProperty("product_sha256", PRODUCT_SHA);
        result.addProperty("scope", scope);
        return result;
    }

    public static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
