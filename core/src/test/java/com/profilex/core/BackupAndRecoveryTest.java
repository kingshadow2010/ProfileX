package com.profilex.core;

import com.profilex.core.backup.BackupManager;
import com.profilex.core.backup.BackupRecord;
import com.profilex.core.capture.SettingsSnapshot;
import com.profilex.core.profile.ResourcePackEntry;
import com.profilex.core.profile.SettingCategory;
import com.profilex.core.profile.SettingValue;
import com.profilex.core.storage.ProfileValidationException;
import com.profilex.core.util.AtomicFileWriter;
import com.profilex.core.util.SafePathResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BackupAndRecoveryTest {

    @Test
    void createsVerifiesAndProtectsLastBackup(@TempDir Path tempDir) throws Exception {
        SafePathResolver paths = new SafePathResolver(tempDir);
        BackupManager mgr = new BackupManager(paths);

        SettingsSnapshot snap = new SettingsSnapshot(
                Instant.now(),
                "1.21",
                Map.of("video.render_distance", SettingValue.ofInt(14)),
                List.of(new ResourcePackEntry("vanilla", "Default", true, 0, true)),
                List.of(),
                null,
                Map.of(),
                List.of()
        );

        BackupRecord rec = mgr.createBackup(snap, "manual", Set.of(SettingCategory.VIDEO), null, null, 5);
        List<BackupManager.BackupSummary> summaries = mgr.listBackups();
        assertEquals(1, summaries.size());
        assertTrue(summaries.get(0).intact());

        BackupRecord loaded = mgr.loadBackupVerified(rec.manifest().backupId());
        assertEquals(SettingValue.ofInt(14), loaded.snapshot().settings().get("video.render_distance"));

        // Never delete the only valid backup
        assertFalse(mgr.deleteBackup(rec.manifest().backupId()));
        assertEquals(1, mgr.listBackups().size());
    }

    @Test
    void detectsCorruptedBackupChecksum(@TempDir Path tempDir) throws Exception {
        SafePathResolver paths = new SafePathResolver(tempDir);
        BackupManager mgr = new BackupManager(paths);

        SettingsSnapshot snap = new SettingsSnapshot(
                Instant.now(), "1.21.11",
                Map.of("audio.master", SettingValue.ofDouble(0.8)),
                List.of(), List.of(), null, Map.of(), List.of()
        );

        BackupRecord rec = mgr.createBackup(snap, "before-apply", Set.of(SettingCategory.AUDIO), UUID.randomUUID(), "Test", 5);
        Path snapshotFile = paths.backupDir(rec.folderName()).resolve("snapshot.json");
        Files.writeString(snapshotFile, Files.readString(snapshotFile) + "\n// tampered");

        List<BackupManager.BackupSummary> list = mgr.listBackups();
        assertFalse(list.get(0).intact());
        assertThrows(ProfileValidationException.class, () -> mgr.loadBackupVerified(rec.manifest().backupId()));
    }

    @Test
    void recoversInterruptedFileWritesAndPendingTransaction(@TempDir Path tempDir) throws Exception {
        SafePathResolver paths = new SafePathResolver(tempDir);
        Files.createDirectories(paths.profilesDir());

        Path target = paths.profileFile(UUID.randomUUID());
        Path bak = target.resolveSibling(target.getFileName() + ".bak");
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(bak, "{\"recovered\":true}");
        Files.writeString(tmp, "{\"incomplete\":true");

        AtomicFileWriter.RecoveryOutcome outcome = AtomicFileWriter.recoverIfNeeded(target);
        assertTrue(outcome.cleanedTempFile());
        assertTrue(outcome.restoredFromBackupCopy());
        assertTrue(Files.exists(target));
        assertFalse(Files.exists(tmp));

        BackupManager mgr = new BackupManager(paths);
        mgr.writePendingTransaction(new BackupManager.PendingTransaction(
                "tx-1", Instant.now(), UUID.randomUUID(), "InterruptedProfile", "backup-123"
        ));
        assertTrue(mgr.readPendingTransaction().isPresent());
        mgr.clearPendingTransaction();
        assertTrue(mgr.readPendingTransaction().isEmpty());
    }
}
