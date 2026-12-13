package com.profilex.core.storage;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.profilex.core.capture.SettingRegistry;
import com.profilex.core.integration.AdapterRegistry;
import com.profilex.core.integration.ThirdPartyAdapter;
import com.profilex.core.profile.AdapterPayload;
import com.profilex.core.profile.Profile;
import com.profilex.core.profile.SettingValue;
import com.profilex.core.util.AtomicFileWriter;
import com.profilex.core.util.HashUtils;
import com.profilex.core.util.SafePathResolver;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Handles portable profile export and validated import (.profilex.json and .profilex.zip).
 */
public final class ImportExportService {
    public static final long MAX_ARCHIVE_COMPRESSED_BYTES = 2 * 1024 * 1024; // 2 MiB
    public static final int MAX_UNCOMPRESSED_BYTES = 4 * 1024 * 1024; // 4 MiB
    public static final int MAX_ARCHIVE_ENTRIES = 10;

    private static final Set<String> ALLOWED_ARCHIVE_ENTRIES = Set.of("manifest.json", "profile.json");
    private static final Set<String> FORBIDDEN_EXTENSIONS = Set.of(
            ".exe", ".dll", ".bat", ".cmd", ".sh", ".ps1", ".vbs", ".js", ".jar", ".class", ".scr", ".com", ".msi"
    );
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public enum CollisionResolution {
        IMPORT_AS_NEW,
        REPLACE_EXISTING,
        CANCEL
    }

    public record ImportReport(
            int compatibleSettingsCount,
            List<String> unsupportedSettings,
            List<String> unavailableAdapters,
            int preservedUnknownFieldsCount,
            List<String> migrationNotes
    ) {}

    public record ImportPreview(
            Profile parsedProfile,
            boolean duplicateUuid,
            UUID collidingProfileId,
            boolean duplicateName,
            List<String> existingNamesWithSameTitle,
            ImportReport report
    ) {
        public boolean hasCollision() {
            return duplicateUuid || duplicateName;
        }
    }

    private final SafePathResolver paths;

    public ImportExportService(SafePathResolver paths) {
        this.paths = Objects.requireNonNull(paths, "paths");
    }

    public Path exportJson(Profile profile, Path destinationFile) throws IOException {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(destinationFile, "destinationFile");
        String json = ProfileSerializer.serialize(profile);
        AtomicFileWriter.writeUtf8(destinationFile, json);
        return destinationFile;
    }

    public Path exportArchive(Profile profile, Path destinationZip) throws IOException {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(destinationZip, "destinationZip");
        String profileJson = ProfileSerializer.serialize(profile);
        String sha256 = HashUtils.sha256Hex(profileJson);

        JsonObject manifest = new JsonObject();
        manifest.addProperty("format", "profilex-archive");
        manifest.addProperty("archiveVersion", 1);
        manifest.addProperty("exportedAt", Instant.now().toString());
        manifest.addProperty("profileId", profile.id().toString());
        manifest.addProperty("profileName", profile.name());
        manifest.addProperty("profileSchemaVersion", profile.schemaVersion());
        manifest.addProperty("profileSha256", sha256);

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            zos.putNextEntry(new ZipEntry("manifest.json"));
            zos.write(GSON.toJson(manifest).getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("profile.json"));
            zos.write(profileJson.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        AtomicFileWriter.writeBytes(destinationZip, baos.toByteArray());
        return destinationZip;
    }

    public Path defaultExportPath(Profile profile, boolean archive) throws IOException {
        Files.createDirectories(paths.exportsDir());
        String base = SafePathResolver.sanitizeFilenameSegment(profile.name(), "profile");
        String ext = archive ? ".profilex.zip" : ".profilex.json";
        String filename = base + "-" + profile.id().toString().substring(0, 8) + ext;
        return paths.resolveSafeSegment(paths.exportsDir(), filename);
    }

    public ImportPreview inspectImport(
            Path sourceFile,
            ProfileRepository repository,
            SettingRegistry settingRegistry,
            AdapterRegistry adapterRegistry) throws IOException, ProfileValidationException {
        Objects.requireNonNull(sourceFile, "sourceFile");
        if (!Files.exists(sourceFile) || !Files.isRegularFile(sourceFile)) {
            throw new ProfileValidationException("Import file does not exist: " + sourceFile.getFileName());
        }
        long size = Files.size(sourceFile);
        if (size == 0) {
            throw new ProfileValidationException("Import file is empty");
        }
        if (size > MAX_ARCHIVE_COMPRESSED_BYTES) {
            throw new ProfileValidationException("Import file exceeds maximum size (" + MAX_ARCHIVE_COMPRESSED_BYTES + " bytes)");
        }

        String lowerName = sourceFile.getFileName().toString().toLowerCase(Locale.ROOT);
        for (String ext : FORBIDDEN_EXTENSIONS) {
            if (lowerName.endsWith(ext)) {
                throw new ProfileValidationException("Rejected potentially executable file extension: " + ext);
            }
        }

        ProfileSerializer.DeserializedProfile deserialized;
        if (lowerName.endsWith(".zip")) {
            deserialized = readFromArchive(sourceFile);
        } else if (lowerName.endsWith(".json")) {
            String raw = Files.readString(sourceFile, StandardCharsets.UTF_8);
            deserialized = ProfileSerializer.deserialize(raw);
        } else {
            throw new ProfileValidationException("Unsupported import file type (expected .profilex.json, .json, or .profilex.zip)");
        }

        Profile parsed = deserialized.profile();
        Optional<Profile> byUuid = repository.findById(parsed.id());
        List<Profile> sameNames = repository.findByName(parsed.name());

        ImportReport report = buildImportReport(parsed, deserialized.migrationNotes(), settingRegistry, adapterRegistry);
        return new ImportPreview(
                parsed,
                byUuid.isPresent(),
                byUuid.map(Profile::id).orElse(null),
                !sameNames.isEmpty(),
                sameNames.stream().map(Profile::name).toList(),
                report
        );
    }

    public Optional<Profile> commitImport(
            ImportPreview preview,
            CollisionResolution resolution,
            ProfileRepository repository) throws IOException {
        Objects.requireNonNull(preview, "preview");
        Objects.requireNonNull(resolution, "resolution");
        if (resolution == CollisionResolution.CANCEL) {
            return Optional.empty();
        }
        Profile parsed = preview.parsedProfile();
        if (resolution == CollisionResolution.REPLACE_EXISTING && preview.duplicateUuid()) {
            repository.save(parsed);
            return Optional.of(parsed);
        }

        // IMPORT_AS_NEW (or no UUID collision)
        UUID newId = preview.duplicateUuid() ? UUID.randomUUID() : parsed.id();
        String newName = parsed.name();
        if (preview.duplicateName() && !newName.endsWith(" (Imported)")) {
            newName = newName + " (Imported)";
        }
        Profile imported = parsed.toBuilder()
                .id(newId)
                .name(newName)
                .lastAppliedAt(null)
                .updatedAt(Instant.now())
                .build();
        repository.save(imported);
        return Optional.of(imported);
    }

    private static ProfileSerializer.DeserializedProfile readFromArchive(Path zipFile)
            throws IOException, ProfileValidationException {
        String manifestJson = null;
        String profileJson = null;
        int entryCount = 0;
        long totalUncompressed = 0;

        try (InputStream fis = Files.newInputStream(zipFile);
             ZipInputStream zis = new ZipInputStream(fis, StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entryCount++;
                if (entryCount > MAX_ARCHIVE_ENTRIES) {
                    throw new ProfileValidationException("Archive contains too many entries (max " + MAX_ARCHIVE_ENTRIES + ")");
                }
                String entryName = entry.getName();
                validateArchiveEntryName(entryName, entry.isDirectory());

                byte[] bytes = readLimited(zis, MAX_UNCOMPRESSED_BYTES - totalUncompressed);
                totalUncompressed += bytes.length;
                if (totalUncompressed > MAX_UNCOMPRESSED_BYTES) {
                    throw new ProfileValidationException("Archive uncompressed content exceeds maximum allowed size");
                }

                String text = new String(bytes, StandardCharsets.UTF_8);
                if ("manifest.json".equals(entryName)) {
                    manifestJson = text;
                } else if ("profile.json".equals(entryName)) {
                    profileJson = text;
                }
                zis.closeEntry();
            }
        }

        if (profileJson == null) {
            throw new ProfileValidationException("Archive does not contain 'profile.json'");
        }
        if (manifestJson != null) {
            validateManifest(manifestJson, profileJson);
        }
        return ProfileSerializer.deserialize(profileJson);
    }

    private static void validateArchiveEntryName(String name, boolean isDirectory) throws ProfileValidationException {
        if (isDirectory) {
            throw new ProfileValidationException("Unexpected directory in profile archive: " + name);
        }
        if (name == null || name.isBlank()) {
            throw new ProfileValidationException("Empty archive entry name");
        }
        if (name.contains("..") || name.startsWith("/") || name.startsWith("\\") || name.contains(":")) {
            throw new ProfileValidationException("Path traversal rejected in archive entry: " + name);
        }
        String lower = name.toLowerCase(Locale.ROOT);
        for (String ext : FORBIDDEN_EXTENSIONS) {
            if (lower.endsWith(ext)) {
                throw new ProfileValidationException("Rejected executable archive entry: " + name);
            }
        }
        if (!ALLOWED_ARCHIVE_ENTRIES.contains(name)) {
            throw new ProfileValidationException("Unexpected archive entry '" + name + "' (only manifest.json and profile.json are permitted)");
        }
    }

    private static void validateManifest(String manifestJson, String profileJson) throws ProfileValidationException {
        try {
            JsonObject m = JsonParser.parseString(manifestJson).getAsJsonObject();
            if (m.has("format") && !"profilex-archive".equals(m.get("format").getAsString())) {
                throw new ProfileValidationException("Unsupported archive format: " + m.get("format").getAsString());
            }
            if (m.has("profileSha256") && !m.get("profileSha256").isJsonNull()) {
                String expected = m.get("profileSha256").getAsString();
                String actual = HashUtils.sha256Hex(profileJson);
                if (!expected.equalsIgnoreCase(actual)) {
                    throw new ProfileValidationException("Archive integrity check failed (SHA-256 mismatch)");
                }
            }
        } catch (ProfileValidationException e) {
            throw e;
        } catch (Exception e) {
            throw new ProfileValidationException("Invalid archive manifest.json: " + e.getMessage(), e);
        }
    }

    private static byte[] readLimited(InputStream is, long maxRemaining) throws IOException, ProfileValidationException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int read;
        long total = 0;
        while ((read = is.read(buf)) != -1) {
            total += read;
            if (total > maxRemaining) {
                throw new ProfileValidationException("Archive entry exceeds uncompressed size limit");
            }
            out.write(buf, 0, read);
        }
        return out.toByteArray();
    }

    private static ImportReport buildImportReport(
            Profile parsed,
            List<String> migrationNotes,
            SettingRegistry settingRegistry,
            AdapterRegistry adapterRegistry) {
        int compatible = 0;
        List<String> unsupported = new ArrayList<>();
        for (Map.Entry<String, SettingValue> e : parsed.settings().entrySet()) {
            String canonical = ProfileMigrator.resolveCanonicalSettingId(e.getKey());
            if (settingRegistry.find(canonical).isPresent()) {
                compatible++;
            } else {
                unsupported.add(e.getKey());
            }
        }
        List<String> unavailableAdapters = new ArrayList<>();
        for (AdapterPayload payload : parsed.adapterPayloads().values()) {
            Optional<ThirdPartyAdapter> adapter = adapterRegistry.find(payload.adapterId());
            if (adapter.isEmpty() || !adapter.get().isAvailable()) {
                unavailableAdapters.add(payload.adapterId() + " (" + payload.modId() + ")");
            }
        }
        int unknownCount = parsed.unknownFields().size();
        return new ImportReport(compatible, unsupported, unavailableAdapters, unknownCount, migrationNotes);
    }
}
