package com.profilex.core.backup;

import com.profilex.core.capture.SettingsSnapshot;

/**
 * Complete loaded backup containing both verified manifest metadata and snapshot data.
 */
public record BackupRecord(
        BackupManifest manifest,
        SettingsSnapshot snapshot,
        String folderName
) {}
