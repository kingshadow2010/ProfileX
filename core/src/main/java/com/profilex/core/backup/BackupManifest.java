package com.profilex.core.backup;

import com.profilex.core.profile.SettingCategory;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Metadata manifest for a stored configuration backup.
 */
public record BackupManifest(
        String backupId,
        Instant timestamp,
        String reason,
        String minecraftVersion,
        Set<SettingCategory> categories,
        UUID profileId,
        String profileName,
        int schemaVersion,
        String snapshotSha256
) {
    public static final int CURRENT_BACKUP_SCHEMA = 1;
}
