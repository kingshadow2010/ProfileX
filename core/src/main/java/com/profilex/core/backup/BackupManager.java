package com.profilex.core.backup;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.profilex.core.capture.SettingsSnapshot;
import com.profilex.core.profile.AdapterPayload;
import com.profilex.core.profile.Profile;
import com.profilex.core.profile.ResourcePackEntry;
import com.profilex.core.profile.SettingCategory;
import com.profilex.core.profile.SettingValue;
import com.profilex.core.profile.ShaderProfileData;
import com.profilex.core.storage.ProfileSerializer;
import com.profilex.core.storage.ProfileValidationException;
import com.profilex.core.util.AtomicFileWriter;
import com.profilex.core.util.HashUtils;
import com.profilex.core.util.SafePathResolver;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Manages pre-apply and manual configuration snapshots with SHA-256 integrity
 * verification, bounded retention, and crash-recovery transaction journals.
 */
public final class BackupManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().serializeNulls().create();
    private static final DateTimeFormatter FOLDER_TS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")
            .withZone(ZoneOffset.UTC);

    public record PendingTransaction(
            String transactionId,
            Instant startedAt,
            UUID profileId,
            String profileName,
            String backupId
    ) {}

    public record BackupSummary(
            BackupManifest manifest,
            String folderName,
            boolean intact,
            String integrityMessage
    ) {}

    private final SafePathResolver paths;

    public BackupManager(SafePathResolver paths) {
        this.paths = Objects.requireNonNull(paths, "paths");
    }

    public synchronized BackupRecord createBackup(
            SettingsSnapshot snapshot,
            String reason,
            Set<SettingCategory> categories,
            UUID profileId,
            String profileName,
            int maxBackups) throws IOException {
        Objects.requireNonNull(snapshot, "snapshot");
        Files.createDirectories(paths.backupsDir());

        Instant now = Instant.now();
        String backupId = UUID.randomUUID().toString();
        String safeReason = SafePathResolver.sanitizeFilenameSegment(reason, "backup");
        String folderName = FOLDER_TS.format(now) + "-" + safeReason + "-" + backupId.substring(0, 8);
        Path dir = paths.backupDir(folderName);
        Files.createDirectories(dir);

        // Serialize snapshot via ProfileSerializer-compatible format
        Profile envelope = Profile.builder()
                .id(UUID.fromString(backupId))
                .name("Backup Snapshot (" + safeReason + ")")
                .minecraftVersion(snapshot.minecraftVersion())
                .includedCategories(categories == null ? EnumSet.allOf(SettingCategory.class) : categories)
                .settings(snapshot.settings())
                .resourcePacks(snapshot.resourcePacks())
                .shaderData(snapshot.shaderData())
                .adapterPayloads(snapshot.adapterPayloads())
                .build();
        String snapshotJson = ProfileSerializer.serialize(envelope);
        String sha256 = HashUtils.sha256Hex(snapshotJson);

        Set<SettingCategory> catCopy = (categories == null || categories.isEmpty())
                ? EnumSet.allOf(SettingCategory.class)
                : EnumSet.copyOf(categories);

        BackupManifest manifest = new BackupManifest(
                backupId,
                now,
                reason == null ? "manual" : reason,
                snapshot.minecraftVersion(),
                catCopy,
                profileId,
                profileName,
                BackupManifest.CURRENT_BACKUP_SCHEMA,
                sha256
        );

        Path snapshotFile = paths.resolveSafeSegment(dir, "snapshot.json");
        Path manifestFile = paths.resolveSafeSegment(dir, "manifest.json");
        AtomicFileWriter.writeUtf8(snapshotFile, snapshotJson);
        AtomicFileWriter.writeUtf8(manifestFile, serializeManifest(manifest));

        enforceRetention(Math.max(1, maxBackups));
        return new BackupRecord(manifest, snapshot, folderName);
    }

    public synchronized List<BackupSummary> listBackups() throws IOException {
        if (!Files.exists(paths.backupsDir())) {
            return List.of();
        }
        List<BackupSummary> summaries = new ArrayList<>();
        try (Stream<Path> dirs = Files.list(paths.backupsDir())) {
            for (Path dir : dirs.filter(Files::isDirectory).toList()) {
                Path manifestFile = dir.resolve("manifest.json");
                Path snapshotFile = dir.resolve("snapshot.json");
                if (!Files.exists(manifestFile) || !Files.exists(snapshotFile)) {
                    continue;
                }
                try {
                    BackupManifest manifest = deserializeManifest(Files.readString(manifestFile, StandardCharsets.UTF_8));
                    String snapshotRaw = Files.readString(snapshotFile, StandardCharsets.UTF_8);
                    String actualHash = HashUtils.sha256Hex(snapshotRaw);
                    boolean intact = actualHash.equalsIgnoreCase(manifest.snapshotSha256());
                    String msg = intact ? "Verified" : "Checksum mismatch (expected "
                            + manifest.snapshotSha256() + ", got " + actualHash + ")";
                    summaries.add(new BackupSummary(manifest, dir.getFileName().toString(), intact, msg));
                } catch (Exception e) {
                    // Surface corrupt backup clearly as non-intact if manifest fails
                    BackupManifest broken = new BackupManifest(
                            dir.getFileName().toString(),
                            Instant.EPOCH,
                            "corrupted",
                            "unknown",
                            Set.of(),
                            null,
                            null,
                            0,
                            ""
                    );
                    summaries.add(new BackupSummary(broken, dir.getFileName().toString(), false, "Unreadable: " + e.getMessage()));
                }
            }
        }
        summaries.sort(Comparator.comparing((BackupSummary s) -> s.manifest().timestamp()).reversed());
        return summaries;
    }

    public synchronized BackupRecord loadBackupVerified(String backupId) throws IOException, ProfileValidationException {
        if (backupId == null || backupId.isBlank()) {
            throw new ProfileValidationException("Backup ID cannot be blank");
        }
        for (BackupSummary summary : listBackups()) {
            if (backupId.equals(summary.manifest().backupId()) || backupId.equals(summary.folderName())) {
                Path dir = paths.backupDir(summary.folderName());
                Path snapshotFile = paths.resolveSafeSegment(dir, "snapshot.json");
                if (!Files.exists(snapshotFile)) {
                    throw new ProfileValidationException("Backup snapshot file is missing");
                }
                String raw = Files.readString(snapshotFile, StandardCharsets.UTF_8);
                String actualHash = HashUtils.sha256Hex(raw);
                if (!actualHash.equalsIgnoreCase(summary.manifest().snapshotSha256())) {
                    throw new ProfileValidationException("Backup integrity check failed: snapshot checksum mismatch");
                }
                Profile envelope = ProfileSerializer.deserialize(raw).profile();
                SettingsSnapshot snapshot = new SettingsSnapshot(
                        summary.manifest().timestamp(),
                        summary.manifest().minecraftVersion(),
                        envelope.settings(),
                        envelope.resourcePacks(),
                        List.of(),
                        envelope.shaderData(),
                        envelope.adapterPayloads(),
                        List.of()
                );
                return new BackupRecord(summary.manifest(), snapshot, summary.folderName());
            }
        }
        throw new ProfileValidationException("Backup not found: " + backupId);
    }

    public synchronized boolean deleteBackup(String backupId) throws IOException {
        List<BackupSummary> all = listBackups();
        long intactCount = all.stream().filter(BackupSummary::intact).count();
        for (BackupSummary summary : all) {
            if (backupId.equals(summary.manifest().backupId()) || backupId.equals(summary.folderName())) {
                if (summary.intact() && intactCount <= 1) {
                    // Never delete the only valid backup
                    return false;
                }
                deleteDirectory(paths.backupDir(summary.folderName()));
                return true;
            }
        }
        return false;
    }

    public synchronized void enforceRetention(int maxBackups) throws IOException {
        List<BackupSummary> all = listBackups();
        List<BackupSummary> intact = all.stream().filter(BackupSummary::intact).toList();
        if (intact.size() <= maxBackups) {
            return;
        }
        // Keep the newest maxBackups intact backups; never drop below 1 intact backup
        int keep = Math.max(1, maxBackups);
        for (int i = keep; i < intact.size(); i++) {
            deleteDirectory(paths.backupDir(intact.get(i).folderName()));
        }
    }

    public synchronized void writePendingTransaction(PendingTransaction tx) throws IOException {
        JsonObject obj = new JsonObject();
        obj.addProperty("transactionId", tx.transactionId());
        obj.addProperty("startedAt", tx.startedAt().toString());
        if (tx.profileId() != null) {
            obj.addProperty("profileId", tx.profileId().toString());
        }
        if (tx.profileName() != null) {
            obj.addProperty("profileName", tx.profileName());
        }
        obj.addProperty("backupId", tx.backupId());
        AtomicFileWriter.writeUtf8(paths.transactionJournalFile(), GSON.toJson(obj));
    }

    public synchronized Optional<PendingTransaction> readPendingTransaction() throws IOException {
        Path txFile = paths.transactionJournalFile();
        AtomicFileWriter.recoverIfNeeded(txFile);
        if (!Files.exists(txFile)) {
            return Optional.empty();
        }
        String raw = Files.readString(txFile, StandardCharsets.UTF_8);
        if (raw.isBlank()) {
            return Optional.empty();
        }
        try {
            JsonObject obj = JsonParser.parseString(raw).getAsJsonObject();
            String txId = obj.get("transactionId").getAsString();
            Instant startedAt = Instant.parse(obj.get("startedAt").getAsString());
            UUID profileId = obj.has("profileId") && !obj.get("profileId").isJsonNull()
                    ? UUID.fromString(obj.get("profileId").getAsString()) : null;
            String profileName = obj.has("profileName") && !obj.get("profileName").isJsonNull()
                    ? obj.get("profileName").getAsString() : "Unknown";
            String backupId = obj.get("backupId").getAsString();
            return Optional.of(new PendingTransaction(txId, startedAt, profileId, profileName, backupId));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    public synchronized void clearPendingTransaction() throws IOException {
        Files.deleteIfExists(paths.transactionJournalFile());
    }

    private static String serializeManifest(BackupManifest m) {
        JsonObject obj = new JsonObject();
        obj.addProperty("backupId", m.backupId());
        obj.addProperty("timestamp", m.timestamp().toString());
        obj.addProperty("reason", m.reason());
        obj.addProperty("minecraftVersion", m.minecraftVersion());
        JsonArray cats = new JsonArray();
        m.categories().forEach(c -> cats.add(c.id()));
        obj.add("categories", cats);
        if (m.profileId() != null) {
            obj.addProperty("profileId", m.profileId().toString());
        } else {
            obj.add("profileId", com.google.gson.JsonNull.INSTANCE);
        }
        if (m.profileName() != null) {
            obj.addProperty("profileName", m.profileName());
        } else {
            obj.add("profileName", com.google.gson.JsonNull.INSTANCE);
        }
        obj.addProperty("schemaVersion", m.schemaVersion());
        obj.addProperty("snapshotSha256", m.snapshotSha256());
        return GSON.toJson(obj);
    }

    private static BackupManifest deserializeManifest(String json) throws ProfileValidationException {
        try {
            JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
            String backupId = obj.get("backupId").getAsString();
            Instant ts = Instant.parse(obj.get("timestamp").getAsString());
            String reason = obj.has("reason") ? obj.get("reason").getAsString() : "unknown";
            String mcVer = obj.has("minecraftVersion") ? obj.get("minecraftVersion").getAsString() : "unknown";
            EnumSet<SettingCategory> cats = EnumSet.noneOf(SettingCategory.class);
            if (obj.has("categories") && obj.get("categories").isJsonArray()) {
                for (JsonElement el : obj.getAsJsonArray("categories")) {
                    SettingCategory.fromId(el.getAsString()).ifPresent(cats::add);
                }
            }
            UUID profileId = obj.has("profileId") && !obj.get("profileId").isJsonNull()
                    ? UUID.fromString(obj.get("profileId").getAsString()) : null;
            String profileName = obj.has("profileName") && !obj.get("profileName").isJsonNull()
                    ? obj.get("profileName").getAsString() : null;
            int schema = obj.has("schemaVersion") ? obj.get("schemaVersion").getAsInt() : 1;
            String sha = obj.get("snapshotSha256").getAsString();
            return new BackupManifest(backupId, ts, reason, mcVer, cats, profileId, profileName, schema, sha);
        } catch (Exception e) {
            throw new ProfileValidationException("Invalid backup manifest: " + e.getMessage(), e);
        }
    }

    private static void deleteDirectory(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        }
    }
}
