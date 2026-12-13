package com.profilex.core.apply;

import com.profilex.core.backup.BackupManager;
import com.profilex.core.backup.BackupRecord;
import com.profilex.core.capture.SettingsSnapshot;
import com.profilex.core.integration.ThirdPartyAdapter;
import com.profilex.core.profile.AdapterPayload;
import com.profilex.core.profile.Profile;
import com.profilex.core.profile.SettingCategory;
import com.profilex.core.profile.SettingValue;
import com.profilex.core.storage.ModSettings;
import com.profilex.core.storage.ModSettingsStore;
import com.profilex.core.storage.ProfileRepository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Central transactional profile application and backup-restore engine.
 * Always snapshots affected settings before applying, runs Minecraft mutations
 * on the client thread, verifies results, and attempts rollback on failure.
 */
public final class ApplyEngine {

    public record ApplyOptions(
            Set<SettingCategory> selectedCategories,
            boolean skipMissingResourcePacks,
            boolean createBackup,
            boolean abortOnSettingFailure
    ) {
        public static ApplyOptions defaults(Set<SettingCategory> categories) {
            return new ApplyOptions(categories, true, true, true);
        }
    }

    private final PlatformSettingsBridge bridge;
    private final BackupManager backupManager;
    private final ProfileRepository repository;
    private final ModSettingsStore modSettingsStore;

    public ApplyEngine(
            PlatformSettingsBridge bridge,
            BackupManager backupManager,
            ProfileRepository repository,
            ModSettingsStore modSettingsStore) {
        this.bridge = Objects.requireNonNull(bridge, "bridge");
        this.backupManager = Objects.requireNonNull(backupManager, "backupManager");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.modSettingsStore = Objects.requireNonNull(modSettingsStore, "modSettingsStore");
    }

    public CompletableFuture<ChangePlan> buildPreviewPlan(Profile profile, Set<SettingCategory> selectedCategories) {
        return bridge.runOnClientThread(() -> {
            SettingsSnapshot current = bridge.captureCurrentSnapshot();
            return ChangePlanner.buildPlan(
                    profile,
                    current,
                    selectedCategories,
                    bridge.settingRegistry(),
                    bridge.adapterRegistry(),
                    bridge.isShaderIntegrationSupported(),
                    bridge::isShaderPackAvailable
            );
        });
    }

    public CompletableFuture<ApplyReport> applyProfile(Profile profile, ApplyOptions options) {
        Objects.requireNonNull(profile, "profile");
        ApplyOptions opts = options == null ? ApplyOptions.defaults(profile.includedCategories()) : options;

        return bridge.runOnClientThread(() -> executeOnClientThread(profile, opts))
                .thenCompose(intermediate -> finalizeReloadAndReport(intermediate));
    }

    public CompletableFuture<ApplyReport> restoreBackup(String backupId) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return backupManager.loadBackupVerified(backupId);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }).thenCompose(record -> bridge.runOnClientThread(() -> executeRestoreOnClientThread(record)))
                .thenCompose(this::finalizeReloadAndReport);
    }

    private record IntermediateApplyState(
            Profile targetProfile,
            ApplyOptions options,
            String backupId,
            SettingsSnapshot preApplySnapshot,
            int appliedCount,
            int unchangedCount,
            int skippedCount,
            List<String> failedItems,
            List<String> skippedReasons,
            List<String> appliedPacks,
            List<String> skippedPacks,
            boolean packsChanged,
            boolean needReload,
            boolean displayReinit,
            boolean restartRequired,
            boolean criticalFailure,
            boolean rollbackAttempted,
            List<String> rollbackNotes,
            boolean isRestoreOperation
    ) {}

    private IntermediateApplyState executeOnClientThread(Profile profile, ApplyOptions opts) throws Exception {
        SettingsSnapshot preSnapshot = bridge.captureCurrentSnapshot();
        ChangePlan plan = ChangePlanner.buildPlan(
                profile,
                preSnapshot,
                opts.selectedCategories(),
                bridge.settingRegistry(),
                bridge.adapterRegistry(),
                bridge.isShaderIntegrationSupported(),
                bridge::isShaderPackAvailable
        );

        // If missing resource packs exist and player chose NOT to skip missing packs, cancel safely
        if (!plan.missingResourcePacks().isEmpty() && !opts.skipMissingResourcePacks()) {
            return new IntermediateApplyState(
                    profile, opts, null, preSnapshot,
                    0, 0, 0, List.of(), List.of("Cancelled due to missing resource pack(s): "
                    + String.join(", ", plan.missingResourcePacks())),
                    List.of(), plan.missingResourcePacks(),
                    false, false, false, false, false, false, List.of(), false
            );
        }

        ModSettings modSettings = modSettingsStore.load();
        String backupId = null;
        if (opts.createBackup() && modSettings.autoBackupBeforeApply()) {
            BackupRecord backup = backupManager.createBackup(
                    preSnapshot,
                    "before-apply-" + profile.name(),
                    plan.selectedCategories(),
                    profile.id(),
                    profile.name(),
                    modSettings.maxBackups()
            );
            backupId = backup.manifest().backupId();
            modSettings.setLastBackupId(backupId);
            modSettingsStore.save(modSettings);
        }

        String txId = UUID.randomUUID().toString();
        backupManager.writePendingTransaction(new BackupManager.PendingTransaction(
                txId, Instant.now(), profile.id(), profile.name(), backupId == null ? "none" : backupId
        ));

        int applied = 0;
        int unchanged = 0;
        int skipped = 0;
        List<String> failed = new ArrayList<>();
        List<String> skippedReasons = new ArrayList<>();
        List<String> appliedSettingIdsForRollback = new ArrayList<>();
        boolean displayReinit = false;
        boolean restartRequired = false;
        boolean needReload = false;
        boolean criticalFailure = false;

        // Deterministic order: non-video/controls -> video -> shaders -> adapters -> resource packs
        List<ChangePlan.ChangeItem> orderedItems = new ArrayList<>(plan.items());
        orderedItems.sort((a, b) -> Integer.compare(orderPriority(a.category()), orderPriority(b.category())));

        for (ChangePlan.ChangeItem item : orderedItems) {
            switch (item.status()) {
                case UNCHANGED -> unchanged++;
                case UNSUPPORTED, MISSING, SKIPPED, INVALID -> {
                    skipped++;
                    skippedReasons.add(item.displayName() + ": " + item.reason());
                }
                case WILL_APPLY -> {
                    if (item.category() == SettingCategory.THIRD_PARTY) {
                        continue; // Handled cleanly per adapter below
                    }
                    PlatformSettingsBridge.SingleSettingApplyResult res =
                            bridge.applySetting(item.settingId(), item.targetValue());
                    if (res.success()) {
                        applied++;
                        appliedSettingIdsForRollback.add(item.settingId());
                        switch (item.requirement()) {
                            case DISPLAY_REINIT -> displayReinit = true;
                            case RESOURCE_RELOAD -> needReload = true;
                            case RESTART_REQUIRED -> restartRequired = true;
                            default -> {}
                        }
                    } else {
                        failed.add(item.displayName() + ": " + res.message());
                        if (opts.abortOnSettingFailure()) {
                            criticalFailure = true;
                            break;
                        }
                    }
                }
            }
            if (criticalFailure) break;
        }

        // Apply third-party adapters if not aborted
        if (!criticalFailure && plan.selectedCategories().contains(SettingCategory.THIRD_PARTY)) {
            for (AdapterPayload payload : profile.adapterPayloads().values()) {
                Optional<ThirdPartyAdapter> adapterOpt = bridge.adapterRegistry().find(payload.adapterId());
                if (adapterOpt.isEmpty() || !adapterOpt.get().isAvailable()) {
                    continue; // Already reported as skipped in plan
                }
                ThirdPartyAdapter adapter = adapterOpt.get();
                ThirdPartyAdapter.ApplyOutcome outcome = adapter.apply(payload);
                if (outcome.success()) {
                    applied += outcome.appliedKeys().size();
                    if (outcome.requiresReload()) needReload = true;
                    if (outcome.requiresRestart()) restartRequired = true;
                } else {
                    failed.add(adapter.displayName() + ": " + outcome.errorMessage());
                    if (opts.abortOnSettingFailure()) {
                        criticalFailure = true;
                        break;
                    }
                }
                skippedReasons.addAll(outcome.skippedReasons());
            }
        }

        // Apply shaders if supported and not aborted
        if (!criticalFailure && plan.selectedCategories().contains(SettingCategory.SHADERS)
                && profile.shaderData() != null && bridge.isShaderIntegrationSupported()) {
            PlatformSettingsBridge.SingleSettingApplyResult shRes = bridge.applyShaderData(profile.shaderData());
            if (shRes.success()) {
                applied++;
            } else {
                skipped++;
                skippedReasons.add("Shaders: " + shRes.message());
            }
        }

        // Apply resource packs
        List<String> appliedPacks = new ArrayList<>();
        List<String> skippedPacks = new ArrayList<>(plan.missingResourcePacks());
        boolean packsChanged = false;
        if (!criticalFailure && plan.selectedCategories().contains(SettingCategory.RESOURCE_PACKS)) {
            PlatformSettingsBridge.ResourcePackApplyResult rpRes =
                    bridge.applyResourcePacks(profile.resourcePacks(), opts.skipMissingResourcePacks());
            appliedPacks.addAll(rpRes.appliedIds());
            for (String s : rpRes.skippedIds()) {
                if (!skippedPacks.contains(s)) skippedPacks.add(s);
            }
            if (!rpRes.success()) {
                failed.add("Resource Packs: " + rpRes.message());
                if (opts.abortOnSettingFailure()) {
                    criticalFailure = true;
                }
            } else if (rpRes.reloadTriggered() || plan.resourcePackOrderWillChange()) {
                packsChanged = true;
                needReload = true;
            }
        }

        // Rollback if critical failure occurred
        boolean rollbackAttempted = false;
        List<String> rollbackNotes = new ArrayList<>();
        if (criticalFailure) {
            rollbackAttempted = true;
            for (String settingId : appliedSettingIdsForRollback) {
                SettingValue prev = preSnapshot.settings().get(settingId);
                if (prev != null) {
                    PlatformSettingsBridge.SingleSettingApplyResult rb = bridge.applySetting(settingId, prev);
                    if (!rb.success()) {
                        rollbackNotes.add("Could not rollback " + settingId + ": " + rb.message());
                    }
                }
            }
            if (packsChanged) {
                bridge.applyResourcePacks(preSnapshot.resourcePacks(), true);
                rollbackNotes.add("Restored previous resource pack selection.");
            }
            if (rollbackNotes.isEmpty()) {
                rollbackNotes.add("Rolled back " + appliedSettingIdsForRollback.size() + " modified setting(s) cleanly.");
            }
        }

        bridge.saveAndRefreshClientState();
        backupManager.clearPendingTransaction();

        return new IntermediateApplyState(
                profile, opts, backupId, preSnapshot,
                applied, unchanged, skipped,
                failed, skippedReasons, appliedPacks, skippedPacks,
                packsChanged, needReload, displayReinit, restartRequired,
                criticalFailure, rollbackAttempted, rollbackNotes, false
        );
    }

    private IntermediateApplyState executeRestoreOnClientThread(BackupRecord record) throws Exception {
        SettingsSnapshot snapshot = record.snapshot();
        int applied = 0;
        List<String> failed = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        boolean displayReinit = false;
        boolean needReload = false;
        boolean restartRequired = false;

        for (Map.Entry<String, SettingValue> entry : snapshot.settings().entrySet()) {
            if (bridge.settingRegistry().find(entry.getKey()).isEmpty()) {
                skipped.add(entry.getKey() + ": unsupported on current client");
                continue;
            }
            PlatformSettingsBridge.SingleSettingApplyResult res =
                    bridge.applySetting(entry.getKey(), entry.getValue());
            if (res.success()) {
                applied++;
                bridge.settingRegistry().find(entry.getKey()).ifPresent(def -> {
                    // Track special requirements via array wrapper if needed
                });
            } else {
                failed.add(entry.getKey() + ": " + res.message());
            }
        }

        for (AdapterPayload payload : snapshot.adapterPayloads().values()) {
            Optional<ThirdPartyAdapter> ad = bridge.adapterRegistry().find(payload.adapterId());
            if (ad.isPresent() && ad.get().isAvailable()) {
                ThirdPartyAdapter.ApplyOutcome out = ad.get().apply(payload);
                if (out.success()) {
                    applied += out.appliedKeys().size();
                    if (out.requiresReload()) needReload = true;
                    if (out.requiresRestart()) restartRequired = true;
                } else {
                    failed.add(ad.get().displayName() + ": " + out.errorMessage());
                }
            }
        }

        List<String> appliedPacks = new ArrayList<>();
        List<String> skippedPacks = new ArrayList<>();
        boolean packsChanged = false;
        if (!snapshot.resourcePacks().isEmpty()) {
            PlatformSettingsBridge.ResourcePackApplyResult rp = bridge.applyResourcePacks(snapshot.resourcePacks(), true);
            appliedPacks.addAll(rp.appliedIds());
            skippedPacks.addAll(rp.skippedIds());
            packsChanged = rp.reloadTriggered();
            if (packsChanged) needReload = true;
        }

        bridge.saveAndRefreshClientState();

        Profile dummyProfile = Profile.builder()
                .id(record.manifest().profileId() != null ? record.manifest().profileId() : UUID.randomUUID())
                .name("Backup: " + record.manifest().reason())
                .build();

        return new IntermediateApplyState(
                dummyProfile, ApplyOptions.defaults(record.manifest().categories()),
                record.manifest().backupId(), snapshot,
                applied, 0, skipped.size(),
                failed, skipped, appliedPacks, skippedPacks,
                packsChanged, needReload, displayReinit, restartRequired,
                false, false, List.of(), true
        );
    }

    private CompletableFuture<ApplyReport> finalizeReloadAndReport(IntermediateApplyState state) {
        if (!state.needReload() || state.criticalFailure()) {
            return CompletableFuture.completedFuture(buildFinalReport(state, false, true));
        }
        return bridge.reloadResourcesIfNeeded(state.packsChanged())
                .handle((ok, ex) -> {
                    boolean succeeded = ex == null && Boolean.TRUE.equals(ok);
                    return buildFinalReport(state, true, succeeded);
                });
    }

    private ApplyReport buildFinalReport(
            IntermediateApplyState s,
            boolean reloadTriggered,
            boolean reloadSucceeded) {
        ApplyReport.ApplyStatus status;
        String summary;
        if (!s.options().skipMissingResourcePacks()
                && s.appliedCount() == 0
                && !s.skippedPacks().isEmpty()
                && !s.isRestoreOperation()) {
            status = ApplyReport.ApplyStatus.CANCELLED;
            summary = "Cancelled: missing resource packs were not skipped.";
        } else if (s.criticalFailure()) {
            boolean cleanRollback = s.rollbackNotes().stream().noneMatch(n -> n.startsWith("Could not"));
            status = cleanRollback
                    ? ApplyReport.ApplyStatus.FAILED_ROLLED_BACK
                    : ApplyReport.ApplyStatus.FAILED_PARTIAL_ROLLBACK;
            summary = "Profile application failed and was rolled back (" + s.failedItems().size() + " error(s)).";
        } else if (!s.failedItems().isEmpty() || s.skippedCount() > 0 || !s.skippedPacks().isEmpty() || !reloadSucceeded) {
            status = ApplyReport.ApplyStatus.PARTIAL_SUCCESS;
            summary = "Applied " + s.appliedCount() + " setting(s) with "
                    + (s.skippedCount() + s.skippedPacks().size()) + " skipped and "
                    + s.failedItems().size() + " failed.";
        } else {
            status = ApplyReport.ApplyStatus.SUCCESS;
            summary = s.isRestoreOperation()
                    ? "Backup restored cleanly (" + s.appliedCount() + " setting(s))."
                    : "Applied profile '" + s.targetProfile().name() + "' (" + s.appliedCount() + " setting(s)).";
        }

        if (!s.isRestoreOperation()
                && (status == ApplyReport.ApplyStatus.SUCCESS || status == ApplyReport.ApplyStatus.PARTIAL_SUCCESS)) {
            try {
                Instant now = Instant.now();
                s.targetProfile().markApplied(now);
                repository.save(s.targetProfile());

                ModSettings ms = modSettingsStore.load();
                ms.setLastAppliedProfileId(s.targetProfile().id());
                ms.setLastAppliedAt(now);
                ms.setLastAppliedStatus(status == ApplyReport.ApplyStatus.SUCCESS ? "SUCCESS" : "PARTIAL");
                ms.recordRecentProfile(s.targetProfile().id());
                modSettingsStore.save(ms);
            } catch (Exception ignored) {
                // Persistence warning should not crash report construction
            }
        }

        return new ApplyReport(
                s.targetProfile().id(),
                s.targetProfile().name(),
                status,
                Instant.now(),
                s.backupId(),
                s.appliedCount(),
                s.unchangedCount(),
                s.skippedCount(),
                List.copyOf(s.failedItems()),
                List.copyOf(s.skippedReasons()),
                List.copyOf(s.appliedPacks()),
                List.copyOf(s.skippedPacks()),
                reloadTriggered,
                reloadSucceeded,
                s.displayReinit(),
                s.restartRequired(),
                s.rollbackAttempted(),
                List.copyOf(s.rollbackNotes()),
                summary
        );
    }

    private static int orderPriority(SettingCategory category) {
        return switch (category) {
            case GAMEPLAY -> 1;
            case AUDIO -> 2;
            case ACCESSIBILITY -> 3;
            case CONTROLS -> 4;
            case VIDEO -> 5;
            case SHADERS -> 6;
            case THIRD_PARTY -> 7;
            case RESOURCE_PACKS -> 8;
        };
    }
}
