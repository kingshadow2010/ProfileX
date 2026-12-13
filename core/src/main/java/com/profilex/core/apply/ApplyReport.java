package com.profilex.core.apply;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Detailed outcome report produced after applying a profile or restoring a backup.
 */
public record ApplyReport(
        UUID profileId,
        String profileName,
        ApplyStatus status,
        Instant completedAt,
        String backupId,
        int appliedCount,
        int unchangedCount,
        int skippedCount,
        List<String> failedItems,
        List<String> skippedReasons,
        List<String> appliedResourcePacks,
        List<String> skippedResourcePacks,
        boolean resourceReloadTriggered,
        boolean resourceReloadSucceeded,
        boolean displayReinitTriggered,
        boolean restartRequired,
        boolean rollbackAttempted,
        List<String> rollbackNotes,
        String summaryMessage
) {
    public enum ApplyStatus {
        SUCCESS,
        PARTIAL_SUCCESS,
        FAILED_ROLLED_BACK,
        FAILED_PARTIAL_ROLLBACK,
        CANCELLED
    }
}
