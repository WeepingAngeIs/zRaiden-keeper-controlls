package dev.anya.raidkeeper.verification;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.anya.raidkeeper.RaidKeeper;
import dev.anya.raidkeeper.config.Json5Patcher;
import dev.anya.raidkeeper.config.KeeperValues;
import dev.anya.raidkeeper.net.KeeperNetwork;
import dev.anya.raidkeeper.server.KeeperProtection;
import dev.anya.raidkeeper.server.KeeperService;
import net.minecraft.SharedConstants;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.locating.IModFile;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;

/** Hosted fixture code only. This source directory is excluded from the production JAR. */
public final class PackagedRuntimeProbe {
    private static final String DEPLOYED_JAVA = "21.0.13.1+2-LTS";
    private static JsonObject observed = new JsonObject();

    private PackagedRuntimeProbe() {}

    /** Observe the actual loader and fail before claiming any runtime check passed. */
    public static synchronized JsonObject capture(String phase, Class<?>... additionalClasses) throws Exception {
        JsonObject identity = new JsonObject();
        identity.addProperty("schema_version", 1);
        identity.addProperty("verified", false);
        identity.addProperty("phase", phase);
        List<String> failures = new ArrayList<>();
        try {
            String manifestProperty = System.getProperty("raidkeeper.verification.manifest");
            if (manifestProperty == null || manifestProperty.isBlank()) {
                throw new IllegalStateException("Packaged-runtime verification manifest is missing");
            }
            JsonObject target = JsonParser.parseString(Files.readString(Path.of(manifestProperty))).getAsJsonObject();
            Path expectedJar = Path.of(target.get("jar_path").getAsString()).toRealPath();
            require(Files.isRegularFile(expectedJar) && expectedJar.toString().endsWith(".jar"),
                    "Expected production archive is not a regular JAR", failures);
            String expectedHash = target.get("sha256").getAsString();
            require(expectedHash.matches("[0-9a-f]{64}"), "Expected archive SHA-256 is invalid", failures);
            String archiveHash = sha256(expectedJar);
            require(archiveHash.equals(expectedHash), "Production archive SHA-256 differs from the selected build", failures);
            require(target.get("main_output_absent").getAsBoolean(), "Main output was not excluded from the fixture classpath", failures);

            var keeperInfo = ModList.get().getModFileById("raidkeeper");
            if (keeperInfo == null) throw new IllegalStateException("Production raidkeeper mod was not loaded");
            IModFile keeperFile = keeperInfo.getFile();
            Path loadedFile = keeperFile.getFilePath();
            boolean sameArchive = Files.isRegularFile(loadedFile) && Files.isSameFile(loadedFile, expectedJar);
            URI moduleOrigin = keeperFile.getSecureJar().moduleDataProvider().uri().normalize();

            JsonObject archive = new JsonObject();
            identity.add("packaged_jar", archive);
            archive.addProperty("filename", expectedJar.getFileName().toString());
            archive.addProperty("path", expectedJar.toString());
            archive.addProperty("bytes", Files.size(expectedJar));
            archive.addProperty("sha256", archiveHash);
            archive.addProperty("expected_sha256", expectedHash);
            archive.addProperty("mod_file_path", loadedFile.toString());
            archive.addProperty("module_uri", moduleOrigin.toString());
            archive.addProperty("origin_matches_expected", sameArchive);
            require(sameArchive, "NeoForge loaded raidkeeper from a different archive or a source directory", failures);

            JsonArray origins = new JsonArray();
            identity.add("class_origins", origins);
            List<Class<?>> classes = new ArrayList<>(List.of(RaidKeeper.class, KeeperService.class,
                    KeeperProtection.class, KeeperNetwork.class, KeeperValues.class, Json5Patcher.class));
            classes.addAll(Arrays.asList(additionalClasses));
            boolean allOriginsMatch = sameArchive;
            for (Class<?> type : classes) {
                var codeSource = type.getProtectionDomain().getCodeSource();
                URI actualOrigin = codeSource == null || codeSource.getLocation() == null
                        ? null : codeSource.getLocation().toURI().normalize();
                // SecureJarHandler uses a union: module URI as the ProtectionDomain code source.
                // Resolve it through the actual ModFile; require its primary path to be this JAR.
                boolean matches = sameArchive && actualOrigin != null
                        && (actualOrigin.equals(moduleOrigin) || actualOrigin.equals(expectedJar.toUri()));
                JsonObject record = new JsonObject();
                record.addProperty("class", type.getName());
                record.addProperty("code_source", actualOrigin == null ? "missing" : actualOrigin.toString());
                record.addProperty("resolved_archive", loadedFile.toString());
                record.addProperty("origin_matches_expected", matches);
                origins.add(record);
                if (type == RaidKeeper.class) archive.addProperty("code_source", record.get("code_source").getAsString());
                require(matches, "Class was not defined from the expected production JAR: " + type.getName(), failures);
                allOriginsMatch &= matches;
            }
            archive.addProperty("origin_matches_expected", allOriginsMatch);

            JsonArray resources = new JsonArray();
            identity.add("resources", resources);
            boolean resourcesMatch = true;
            boolean testsExcluded = true;
            HashSet<String> entries = new HashSet<>();
            try (ZipFile packaged = new ZipFile(expectedJar.toFile())) {
                var iterator = packaged.entries();
                while (iterator.hasMoreElements()) {
                    var entry = iterator.nextElement();
                    String name = entry.getName();
                    require(entries.add(name), "Duplicate entry in production JAR: " + name, failures);
                    if (entry.isDirectory()) continue;
                    boolean isFixture = name.contains("/gametest/") || name.contains("/visualtest/")
                            || name.contains("/verification/") || name.startsWith("data/raidkeeper_tests/")
                            || name.contains("raidkeeper-tests") || name.contains("raidkeeper-visualtest");
                    testsExcluded &= !isFixture;
                    require(!isFixture, "Test-only content leaked into the production JAR: " + name, failures);
                    byte[] packagedBytes;
                    try (InputStream input = packaged.getInputStream(entry)) { packagedBytes = input.readAllBytes(); }
                    Path liveResource = keeperFile.findResource(name.split("/"));
                    boolean matches = Files.isRegularFile(liveResource)
                            && Arrays.equals(packagedBytes, Files.readAllBytes(liveResource));
                    JsonObject record = new JsonObject();
                    record.addProperty("path", name);
                    record.addProperty("source_uri", liveResource.toUri().toString());
                    record.addProperty("sha256", sha256(packagedBytes));
                    record.addProperty("matches_packaged_bytes", matches);
                    resources.add(record);
                    resourcesMatch &= matches;
                    require(matches, "Loaded module resource differs from packaged bytes: " + name, failures);
                }
            }
            require(entries.contains("raidkeeper.mixins.json") && entries.contains("META-INF/neoforge.mods.toml"),
                    "Production mod resources are absent from the JAR", failures);
            archive.addProperty("resources_verified", resourcesMatch);
            archive.addProperty("tests_excluded", testsExcluded);

            JsonObject loaded = loadedMods();
            identity.add("loaded_mods", loaded);
            Map<String, String> versions = new LinkedHashMap<>();
            versions.put("minecraft", "1.21.1");
            versions.put("neoforge", "21.1.249");
            versions.put("cobblemon", "1.8.4+1.21.1");
            versions.put("cobblemonraiddens", "0.14.2+1.21.1");
            versions.put("asymmetricbattles", "1.4.2+1.21.1");
            versions.put("mega_showdown", "1.3.3+1.8.4+1.21.1-release");
            versions.put("raidkeeper", target.get("version").getAsString());
            JsonObject expectedVersions = new JsonObject();
            identity.add("expected_versions", expectedVersions);
            versions.forEach((id, version) -> {
                expectedVersions.addProperty(id, version);
                require(loaded.has(id) && loaded.getAsJsonObject(id).get("version").getAsString().equals(version),
                        "Unexpected or missing loaded version for " + id + "; expected " + version, failures);
            });
            require(SharedConstants.getCurrentVersion().getName().equals("1.21.1"),
                    "Actual Minecraft runtime is not 1.21.1", failures);
            verifyPinnedHash(loaded, "cobblemon", "89306baca7b4332fc4dcc448507b45ca0133254c70f77990a63c500ed9a7b863", failures);
            verifyPinnedHash(loaded, "cobblemonraiddens", "d3926cfcd26af4a35fd1382fe0bb48de915dba87a84741c9ebe2e593a730616b", failures);
            verifyPinnedHash(loaded, "asymmetricbattles", "5d56bc196f041250811e6e27b83a37074fe72ccbba3d2ef639775b4b6ad9e8ab", failures);
            verifyPinnedHash(loaded, "mega_showdown", "58f00a27068bcdfdb2c7866b54ef818e7f7812911346b6e9b59b0ff0bb1956ac", failures);
            if (loaded.has("openpartiesandclaims")) {
                verifyPinnedHash(loaded, "openpartiesandclaims", "77eadbbb7cbd7298d9a99070ebde552b765dd91bdad5054c9f845a17d2931765", failures);
            }
            JsonObject java = javaIdentity();
            identity.add("java", java);
            require(java.get("matches_deployed_runtime").getAsBoolean(),
                    "Fixture JVM does not match deployed Eclipse Adoptium " + DEPLOYED_JAVA, failures);
            identity.addProperty("verified", failures.isEmpty());
            if (!failures.isEmpty()) throw new IllegalStateException(String.join("; ", failures));
            return identity.deepCopy();
        } catch (Exception | LinkageError failure) {
            identity.addProperty("verified", false);
            identity.addProperty("error", failure.toString());
            throw failure;
        } finally {
            JsonArray errors = new JsonArray();
            failures.forEach(errors::add);
            identity.add("validation_errors", errors);
            observed = identity.deepCopy();
            String safePhase = phase.replaceAll("[^a-zA-Z0-9_-]", "_");
            Files.writeString(Path.of("runtime-identity-" + safePhase + ".json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(identity));
        }
    }

    public static synchronized JsonObject latest() { return observed.deepCopy(); }

    public static String loadedVersion(String id) {
        return ModList.get().getMods().stream().filter(mod -> mod.getModId().equals(id))
                .findFirst().map(mod -> mod.getVersion().toString()).orElse("not loaded");
    }

    private static JsonObject loadedMods() throws IOException {
        JsonObject loaded = new JsonObject();
        Map<Path, String> hashes = new HashMap<>();
        var mods = new ArrayList<>(ModList.get().getMods());
        mods.sort(Comparator.comparing(mod -> mod.getModId()));
        for (var mod : mods) {
            JsonObject detail = new JsonObject();
            detail.addProperty("version", mod.getVersion().toString());
            var fileInfo = ModList.get().getModFileById(mod.getModId());
            if (fileInfo != null) {
                Path file = fileInfo.getFile().getFilePath();
                boolean archive = Files.isRegularFile(file) && file.getFileName().toString().endsWith(".jar");
                detail.addProperty("file", file.toString());
                detail.addProperty("packaged_file", archive);
                if (archive) {
                    String digest = hashes.get(file);
                    if (digest == null) { digest = sha256(file); hashes.put(file, digest); }
                    detail.addProperty("bytes", Files.size(file));
                    detail.addProperty("sha256", digest);
                }
            }
            loaded.add(mod.getModId(), detail);
        }
        return loaded;
    }

    private static void verifyPinnedHash(JsonObject loaded, String id, String expected, List<String> failures) {
        JsonObject detail = loaded.has(id) ? loaded.getAsJsonObject(id) : new JsonObject();
        detail.addProperty("expected_sha256", expected);
        require(detail.has("sha256") && detail.get("sha256").getAsString().equals(expected),
                "Loaded " + id + " JAR differs from the audited exact upstream file", failures);
    }

    private static JsonObject javaIdentity() {
        JsonObject java = new JsonObject();
        java.addProperty("version", System.getProperty("java.version"));
        java.addProperty("runtime_version", System.getProperty("java.runtime.version"));
        java.addProperty("vendor", System.getProperty("java.vendor"));
        java.addProperty("vm_name", System.getProperty("java.vm.name"));
        java.addProperty("vm_version", System.getProperty("java.vm.version"));
        java.addProperty("specification_version", System.getProperty("java.specification.version"));
        java.addProperty("os_name", System.getProperty("os.name"));
        java.addProperty("os_arch", System.getProperty("os.arch"));
        java.addProperty("deployed_runtime_reference", "Eclipse Adoptium OpenJDK 64-Bit Server VM " + DEPLOYED_JAVA + "; Linux amd64");
        java.addProperty("matches_deployed_runtime", "21".equals(System.getProperty("java.specification.version"))
                && "21.0.13.1".equals(System.getProperty("java.version"))
                && DEPLOYED_JAVA.equals(System.getProperty("java.runtime.version"))
                && DEPLOYED_JAVA.equals(System.getProperty("java.vm.version"))
                && "Eclipse Adoptium".equals(System.getProperty("java.vendor"))
                && "OpenJDK 64-Bit Server VM".equals(System.getProperty("java.vm.name"))
                && "Linux".equals(System.getProperty("os.name"))
                && "amd64".equals(System.getProperty("os.arch")));
        return java;
    }

    private static void require(boolean condition, String message, List<String> failures) {
        if (!condition) failures.add(message);
    }

    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    private static String sha256(byte[] bytes) { return HexFormat.of().formatHex(digest().digest(bytes)); }

    private static String sha256(Path file) throws IOException {
        MessageDigest digest = digest();
        try (InputStream input = Files.newInputStream(file)) {
            byte[] buffer = new byte[65536];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
