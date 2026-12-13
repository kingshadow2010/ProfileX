package com.profilex.core.util;

import java.nio.file.Path;
import java.util.Objects;
import java.util.UUID;

/**
 * Resolves and validates paths inside the ProfileX storage root,
 * rejecting path traversal, absolute overrides, and unsafe filenames.
 */
public final class SafePathResolver {
    private final Path rootDir;
    private final Path profilesDir;
    private final Path backupsDir;
    private final Path importsTempDir;
    private final Path exportsDir;
    private final Path settingsFile;
    private final Path transactionJournalFile;

    public SafePathResolver(Path rootDir) {
        this.rootDir = Objects.requireNonNull(rootDir, "rootDir").toAbsolutePath().normalize();
        this.profilesDir = resolveChild(this.rootDir, "profiles");
        this.backupsDir = resolveChild(this.rootDir, "backups");
        this.importsTempDir = resolveChild(this.rootDir, "imports-temp");
        this.exportsDir = resolveChild(this.rootDir, "exports");
        this.settingsFile = resolveChild(this.rootDir, "settings.json");
        this.transactionJournalFile = resolveChild(this.rootDir, "pending-apply.json");
    }

    public Path rootDir() {
        return rootDir;
    }

    public Path profilesDir() {
        return profilesDir;
    }

    public Path backupsDir() {
        return backupsDir;
    }

    public Path importsTempDir() {
        return importsTempDir;
    }

    public Path exportsDir() {
        return exportsDir;
    }

    public Path settingsFile() {
        return settingsFile;
    }

    public Path transactionJournalFile() {
        return transactionJournalFile;
    }

    public Path profileFile(UUID profileId) {
        Objects.requireNonNull(profileId, "profileId");
        return resolveChild(profilesDir, profileId + ".json");
    }

    public Path backupDir(String folderName) {
        return resolveSafeSegment(backupsDir, folderName);
    }

    public Path resolveChild(Path parent, String relative) {
        Objects.requireNonNull(parent, "parent");
        if (relative == null || relative.isBlank()) {
            throw new IllegalArgumentException("Relative path must not be blank");
        }
        if (relative.contains("..") || relative.startsWith("/") || relative.startsWith("\\") || relative.contains(":")) {
            throw new SecurityException("Unsafe path segment rejected: " + relative);
        }
        Path normalizedParent = parent.toAbsolutePath().normalize();
        Path resolved = normalizedParent.resolve(relative).normalize();
        if (!resolved.startsWith(normalizedParent)) {
            throw new SecurityException("Path traversal rejected: " + relative);
        }
        return resolved;
    }

    public Path resolveSafeSegment(Path parent, String singleSegment) {
        if (singleSegment == null || singleSegment.isBlank()) {
            throw new IllegalArgumentException("Path segment must not be blank");
        }
        if (singleSegment.contains("/") || singleSegment.contains("\\") || singleSegment.contains("..")) {
            throw new SecurityException("Unsafe path segment rejected: " + singleSegment);
        }
        return resolveChild(parent, singleSegment);
    }

    public static String sanitizeFilenameSegment(String input, String fallback) {
        if (input == null || input.isBlank()) {
            return fallback;
        }
        String cleaned = input.replaceAll("[^a-zA-Z0-9._-]", "_").replaceAll("_+", "_");
        while (cleaned.startsWith(".") || cleaned.startsWith("_")) {
            cleaned = cleaned.substring(1);
        }
        if (cleaned.isBlank()) {
            return fallback;
        }
        return cleaned.length() > 64 ? cleaned.substring(0, 64) : cleaned;
    }
}
