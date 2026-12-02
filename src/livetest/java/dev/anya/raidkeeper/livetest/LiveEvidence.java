package dev.anya.raidkeeper.livetest;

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
public final class LiveEvidence {
    public static final String PLAYER = "KeeperClient";
    public static final String ADDRESS = "127.0.0.1:25565";
    public static final String PRODUCT_SHA = "8abc674711bde9e23cfa30077f96070dddbf9dd840705400fd209f3fb0f76a4b";
    private static final String CARRY_SHA = "d4f9576b6593db9486a89d35c1d84c31ee89141d99dbae2aa470350ab53c4e09";

    private LiveEvidence() {}

    public static void requireHosted() {
        require("true".equals(System.getenv("GITHUB_ACTIONS"))
                        && Boolean.getBoolean("raidkeeper.livetest.enabled"),
                "Connected fixtures may run only in the authorized hosted workflow");
        require(ADDRESS.equals(System.getProperty("raidkeeper.livetest.address")),
                "The fixture must use only its fixed loopback server");
    }

    public static Path directory() throws IOException {
        requireHosted();
        String configured = System.getProperty("raidkeeper.livetest.evidence");
        require(configured != null, "Hosted evidence directory is missing");
        Path directory = Path.of(configured).toAbsolutePath().normalize();
        require(directory.getFileName().toString().equals("live-evidence"), "Unexpected evidence directory");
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
                        && product.get("bytes").getAsLong() == 104618L,
                "This continuation must load the exact already-tested beta.2 product");
        JsonObject carry = identity.getAsJsonObject("loaded_mods").getAsJsonObject("carryon");
        require(carry != null && "2.2.6".equals(carry.get("version").getAsString())
                        && CARRY_SHA.equals(carry.get("sha256").getAsString()),
                "Connected verification requires the exact verified official Carry On 2.2.6 fixture");
        return identity;
    }

    public static JsonObject provenance(String scope) {
        JsonObject result = new JsonObject();
        result.addProperty("schema_version", 1);
        result.addProperty("repository", System.getenv("GITHUB_REPOSITORY"));
        result.addProperty("run_id", System.getenv("GITHUB_RUN_ID"));
        result.addProperty("commit", System.getenv("GITHUB_SHA"));
        result.addProperty("run_url", "https://github.com/" + System.getenv("GITHUB_REPOSITORY")
                + "/actions/runs/" + System.getenv("GITHUB_RUN_ID"));
        result.addProperty("original_jar_build_commit", "67e6de6a6c2d775ff58e9ab03c45d949f30e9980");
        result.addProperty("original_jar_build_run", "46536710017");
        result.addProperty("scope", scope);
        return result;
    }

    public static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
