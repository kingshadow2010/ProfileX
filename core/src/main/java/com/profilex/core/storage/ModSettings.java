package com.profilex.core.storage;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Persistent settings for ProfileX itself (stored in config/profilex/settings.json).
 */
public final class ModSettings {
    public static final int DEFAULT_MAX_BACKUPS = 25;
    public static final int MAX_RECENT_PROFILES = 10;

    private UUID lastAppliedProfileId;
    private Instant lastAppliedAt;
    private String lastAppliedStatus = "NONE"; // NONE, SUCCESS, PARTIAL, FAILED
    private String lastBackupId;
    private boolean autoBackupBeforeApply = true;
    private int maxBackups = DEFAULT_MAX_BACKUPS;
    private boolean createTemplatesOnFirstRun = false;
    private final List<UUID> recentProfileIds = new ArrayList<>();

    public UUID lastAppliedProfileId() {
        return lastAppliedProfileId;
    }

    public void setLastAppliedProfileId(UUID lastAppliedProfileId) {
        this.lastAppliedProfileId = lastAppliedProfileId;
    }

    public Instant lastAppliedAt() {
        return lastAppliedAt;
    }

    public void setLastAppliedAt(Instant lastAppliedAt) {
        this.lastAppliedAt = lastAppliedAt;
    }

    public String lastAppliedStatus() {
        return lastAppliedStatus;
    }

    public void setLastAppliedStatus(String lastAppliedStatus) {
        this.lastAppliedStatus = lastAppliedStatus == null ? "NONE" : lastAppliedStatus;
    }

    public String lastBackupId() {
        return lastBackupId;
    }

    public void setLastBackupId(String lastBackupId) {
        this.lastBackupId = lastBackupId;
    }

    public boolean autoBackupBeforeApply() {
        return autoBackupBeforeApply;
    }

    public void setAutoBackupBeforeApply(boolean autoBackupBeforeApply) {
        this.autoBackupBeforeApply = autoBackupBeforeApply;
    }

    public int maxBackups() {
        return maxBackups;
    }

    public void setMaxBackups(int maxBackups) {
        this.maxBackups = Math.max(1, Math.min(200, maxBackups));
    }

    public boolean createTemplatesOnFirstRun() {
        return createTemplatesOnFirstRun;
    }

    public void setCreateTemplatesOnFirstRun(boolean createTemplatesOnFirstRun) {
        this.createTemplatesOnFirstRun = createTemplatesOnFirstRun;
    }

    public List<UUID> recentProfileIds() {
        return Collections.unmodifiableList(recentProfileIds);
    }

    public void recordRecentProfile(UUID profileId) {
        if (profileId == null) return;
        recentProfileIds.remove(profileId);
        recentProfileIds.add(0, profileId);
        while (recentProfileIds.size() > MAX_RECENT_PROFILES) {
            recentProfileIds.remove(recentProfileIds.size() - 1);
        }
    }

    public void removeProfileReference(UUID profileId) {
        if (profileId == null) return;
        recentProfileIds.remove(profileId);
        if (profileId.equals(lastAppliedProfileId)) {
            lastAppliedProfileId = null;
            lastAppliedAt = null;
            lastAppliedStatus = "NONE";
        }
    }
}
