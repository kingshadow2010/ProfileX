package com.profilex.core;

import com.profilex.core.apply.ApplyEngine;
import com.profilex.core.apply.ApplyReport;
import com.profilex.core.apply.ChangePlan;
import com.profilex.core.apply.ChangePlanner;
import com.profilex.core.apply.PlatformSettingsBridge;
import com.profilex.core.apply.ProfileComparator;
import com.profilex.core.backup.BackupManager;
import com.profilex.core.capture.SettingDefinition;
import com.profilex.core.capture.SettingRegistry;
import com.profilex.core.capture.SettingsSnapshot;
import com.profilex.core.integration.AdapterRegistry;
import com.profilex.core.integration.ThirdPartyAdapter;
import com.profilex.core.profile.AdapterPayload;
import com.profilex.core.profile.ApplyRequirement;
import com.profilex.core.profile.Profile;
import com.profilex.core.profile.ResourcePackEntry;
import com.profilex.core.profile.SettingCategory;
import com.profilex.core.profile.SettingValue;
import com.profilex.core.profile.ShaderProfileData;
import com.profilex.core.storage.ImportExportService;
import com.profilex.core.storage.ModSettingsStore;
import com.profilex.core.storage.ProfileRepository;
import com.profilex.core.storage.ProfileValidationException;
import com.profilex.core.util.SafePathResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class ApplyEngineAndPlannerTest {

    private static final class FakeBridge implements PlatformSettingsBridge {
        final SettingRegistry registry = new SettingRegistry();
        final AdapterRegistry adapters = new AdapterRegistry();
        final Map<String, SettingValue> liveSettings = new LinkedHashMap<>();
        final List<ResourcePackEntry> livePacks = new ArrayList<>();
        final List<ResourcePackEntry> availablePacks = new ArrayList<>();
        String failOnSettingId = null;

        FakeBridge() {
            registry.register(SettingDefinition.integer("video.render_distance", SettingCategory.VIDEO, "Render Distance", ApplyRequirement.IMMEDIATE, 2, 32));
            registry.register(SettingDefinition.bool("video.vsync", SettingCategory.VIDEO, "VSync", ApplyRequirement.IMMEDIATE));
            registry.register(SettingDefinition.dbl("audio.master", SettingCategory.AUDIO, "Master Volume", ApplyRequirement.IMMEDIATE, 0.0, 1.0));
            registry.register(SettingDefinition.keybind("keybind.key.forward", "Walk Forwards"));
            registry.register(SettingDefinition.keybind("keybind.key.jump", "Jump"));

            liveSettings.put("video.render_distance", SettingValue.ofInt(12));
            liveSettings.put("video.vsync", SettingValue.ofBoolean(true));
            liveSettings.put("audio.master", SettingValue.ofDouble(1.0));
            liveSettings.put("keybind.key.forward", SettingValue.ofKeybind(new SettingValue.KeybindData("key.keyboard", 87, "W", List.of())));
            liveSettings.put("keybind.key.jump", SettingValue.ofKeybind(new SettingValue.KeybindData("key.keyboard", 32, "Space", List.of())));

            ResourcePackEntry vanilla = new ResourcePackEntry("vanilla", "Default", true, 0, true);
            ResourcePackEntry pvpPack = new ResourcePackEntry("file/PvP.zip", "PvP Pack", false, 1, false);
            livePacks.add(vanilla);
            availablePacks.add(vanilla);
            availablePacks.add(pvpPack);
        }

        @Override public String minecraftVersion() { return "1.21"; }
        @Override public String modLoaderDescription() { return "fabric-loader:0.18.4"; }
        @Override public SettingRegistry settingRegistry() { return registry; }
        @Override public AdapterRegistry adapterRegistry() { return adapters; }

        @Override
        public SettingsSnapshot captureCurrentSnapshot() {
            return new SettingsSnapshot(Instant.now(), "1.21", liveSettings, livePacks, availablePacks, null, Map.of(), List.of());
        }

        @Override
        public SettingsSnapshot captureCategories(Set<SettingCategory> categories) {
            return captureCurrentSnapshot();
        }

        @Override
        public SingleSettingApplyResult applySetting(String settingId, SettingValue targetValue) {
            if (settingId.equals(failOnSettingId)) {
                return SingleSettingApplyResult.fail("Simulated failure on " + settingId);
            }
            liveSettings.put(settingId, targetValue);
            return SingleSettingApplyResult.ok();
        }

        @Override
        public ResourcePackApplyResult applyResourcePacks(List<ResourcePackEntry> desiredPacks, boolean skipMissing) {
            List<String> applied = new ArrayList<>();
            List<String> skipped = new ArrayList<>();
            livePacks.clear();
            for (ResourcePackEntry e : desiredPacks) {
                boolean exists = availablePacks.stream().anyMatch(a -> a.id().equals(e.id()));
                if (!exists) {
                    skipped.add(e.id());
                } else if (e.enabled()) {
                    livePacks.add(e);
                    applied.add(e.id());
                }
            }
            return new ResourcePackApplyResult(true, applied, skipped, true, "Updated");
        }

        @Override
        public SingleSettingApplyResult applyShaderData(ShaderProfileData shaderData) {
            return SingleSettingApplyResult.fail("Unsupported");
        }

        @Override public boolean isShaderIntegrationSupported() { return false; }
        @Override public boolean isShaderPackAvailable(String packName) { return false; }
        @Override public void saveAndRefreshClientState() {}

        @Override
        public CompletableFuture<Boolean> reloadResourcesIfNeeded(boolean packsChanged) {
            return CompletableFuture.completedFuture(true);
        }

        @Override
        public <T> CompletableFuture<T> runOnClientThread(Callable<T> action) {
            try {
                return CompletableFuture.completedFuture(action.call());
            } catch (Exception e) {
                return CompletableFuture.failedFuture(e);
            }
        }
    }

    @Test
    void detectsKeybindConflictsMissingPacksAndUnsupportedSettings() {
        FakeBridge bridge = new FakeBridge();
        Profile profile = Profile.builder()
                .name("PvP Conflict")
                .minecraftVersion("1.21")
                .includeCategory(SettingCategory.CONTROLS)
                .includeCategory(SettingCategory.VIDEO)
                .includeCategory(SettingCategory.RESOURCE_PACKS)
                .includeCategory(SettingCategory.THIRD_PARTY)
                .putSetting("keybind.key.forward", SettingValue.ofKeybind(new SettingValue.KeybindData("key.keyboard", 32, "Space", List.of())))
                .putSetting("video.nonexistent_future_opt", SettingValue.ofBoolean(true))
                .resourcePacks(List.of(
                        new ResourcePackEntry("vanilla", "Default", true, 0, true),
                        new ResourcePackEntry("file/MissingPack.zip", "Missing", true, 1, false)
                ))
                .putAdapterPayload("sodium", new AdapterPayload("sodium", "sodium", 1, Map.of("x", SettingValue.ofInt(1)), Map.of()))
                .build();

        ChangePlan plan = ChangePlanner.buildPlan(
                profile,
                bridge.captureCurrentSnapshot(),
                Set.of(SettingCategory.CONTROLS, SettingCategory.VIDEO, SettingCategory.RESOURCE_PACKS, SettingCategory.THIRD_PARTY),
                bridge.settingRegistry(),
                bridge.adapterRegistry(),
                false,
                s -> false
        );

        assertEquals(1, plan.keybindConflicts().size());
        assertEquals(List.of("file/MissingPack.zip"), plan.missingResourcePacks());
        assertEquals(1, plan.unavailableAdapters().size());
        assertTrue(plan.items().stream().anyMatch(i -> i.status() == ChangePlan.ChangeStatus.UNSUPPORTED));
    }

    @Test
    void selectiveCategoryApplyLeavesOtherCategoriesUnchanged(@TempDir Path tempDir) throws Exception {
        FakeBridge bridge = new FakeBridge();
        SafePathResolver paths = new SafePathResolver(tempDir);
        ProfileRepository repo = new ProfileRepository(paths);
        BackupManager backupMgr = new BackupManager(paths);
        ModSettingsStore settingsStore = new ModSettingsStore(paths);
        ApplyEngine engine = new ApplyEngine(bridge, backupMgr, repo, settingsStore);

        Profile profile = Profile.builder()
                .name("Selective")
                .includeCategory(SettingCategory.VIDEO)
                .includeCategory(SettingCategory.AUDIO)
                .putSetting("video.render_distance", SettingValue.ofInt(6))
                .putSetting("audio.master", SettingValue.ofDouble(0.25))
                .build();
        repo.save(profile);

        // Apply only AUDIO
        ApplyReport report = engine.applyProfile(profile, ApplyEngine.ApplyOptions.defaults(Set.of(SettingCategory.AUDIO))).get();
        assertEquals(ApplyReport.ApplyStatus.SUCCESS, report.status());
        assertEquals(SettingValue.ofDouble(0.25), bridge.liveSettings.get("audio.master"));
        assertEquals(SettingValue.ofInt(12), bridge.liveSettings.get("video.render_distance")); // unchanged!
    }

    @Test
    void rollsBackOnFailureAndTracksActiveMatchDrift(@TempDir Path tempDir) throws Exception {
        FakeBridge bridge = new FakeBridge();
        SafePathResolver paths = new SafePathResolver(tempDir);
        ProfileRepository repo = new ProfileRepository(paths);
        BackupManager backupMgr = new BackupManager(paths);
        ModSettingsStore settingsStore = new ModSettingsStore(paths);
        ApplyEngine engine = new ApplyEngine(bridge, backupMgr, repo, settingsStore);

        Profile profile = Profile.builder()
                .name("Failing Profile")
                .includeCategory(SettingCategory.AUDIO)
                .includeCategory(SettingCategory.VIDEO)
                .putSetting("audio.master", SettingValue.ofDouble(0.5))
                .putSetting("video.render_distance", SettingValue.ofInt(8))
                .build();
        repo.save(profile);

        bridge.failOnSettingId = "video.render_distance";
        ApplyReport report = engine.applyProfile(profile, ApplyEngine.ApplyOptions.defaults(Set.of(SettingCategory.AUDIO, SettingCategory.VIDEO))).get();
        assertEquals(ApplyReport.ApplyStatus.FAILED_ROLLED_BACK, report.status());
        assertTrue(report.rollbackAttempted());
        // audio.master must be rolled back to 1.0!
        assertEquals(SettingValue.ofDouble(1.0), bridge.liveSettings.get("audio.master"));

        // Now succeed and verify active match & drift detection
        bridge.failOnSettingId = null;
        ApplyReport ok = engine.applyProfile(profile, ApplyEngine.ApplyOptions.defaults(Set.of(SettingCategory.AUDIO, SettingCategory.VIDEO))).get();
        assertEquals(ApplyReport.ApplyStatus.SUCCESS, ok.status());
        assertEquals(ProfileComparator.ActiveMatchState.EXACT_MATCH,
                ProfileComparator.checkActiveProfileMatch(profile, bridge.captureCurrentSnapshot(), bridge.settingRegistry()).state());

        bridge.liveSettings.put("video.render_distance", SettingValue.ofInt(20));
        ProfileComparator.LiveMatchReport drifted = ProfileComparator.checkActiveProfileMatch(profile, bridge.captureCurrentSnapshot(), bridge.settingRegistry());
        assertEquals(ProfileComparator.ActiveMatchState.MODIFIED_SINCE_APPLY, drifted.state());
        assertEquals(List.of("Render Distance"), drifted.driftedSettingNames());
    }

    @Test
    void importExportRoundTripAndRejectsPathTraversal(@TempDir Path tempDir) throws Exception {
        FakeBridge bridge = new FakeBridge();
        SafePathResolver paths = new SafePathResolver(tempDir);
        ProfileRepository repo = new ProfileRepository(paths);
        ImportExportService ies = new ImportExportService(paths);

        Profile profile = Profile.builder()
                .name("Export Me")
                .includeCategory(SettingCategory.VIDEO)
                .putSetting("video.render_distance", SettingValue.ofInt(18))
                .build();
        repo.save(profile);

        Path zipFile = ies.exportArchive(profile, tempDir.resolve("export.profilex.zip"));
        ImportExportService.ImportPreview preview = ies.inspectImport(zipFile, repo, bridge.settingRegistry(), bridge.adapterRegistry());
        assertTrue(preview.duplicateUuid());
        assertTrue(preview.duplicateName());

        Profile importedAsNew = ies.commitImport(preview, ImportExportService.CollisionResolution.IMPORT_AS_NEW, repo).orElseThrow();
        assertNotEquals(profile.id(), importedAsNew.id());
        assertEquals(SettingValue.ofInt(18), importedAsNew.settings().get("video.render_distance"));

        // Zip-slip rejection
        Path evilZip = tempDir.resolve("evil.zip");
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            zos.putNextEntry(new ZipEntry("../escape.txt"));
            zos.write("bad".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        Files.write(evilZip, baos.toByteArray());
        assertThrows(ProfileValidationException.class,
                () -> ies.inspectImport(evilZip, repo, bridge.settingRegistry(), bridge.adapterRegistry()));

        // Direct SafePathResolver traversal check
        assertThrows(SecurityException.class, () -> paths.resolveChild(tempDir, "../../etc/passwd"));
    }

    @Test
    void comparesTwoProfilesByCategory() {
        FakeBridge bridge = new FakeBridge();
        Profile a = Profile.builder().name("A").putSetting("video.render_distance", SettingValue.ofInt(8))
                .putSetting("audio.master", SettingValue.ofDouble(1.0)).build();
        Profile b = Profile.builder().name("B").putSetting("video.render_distance", SettingValue.ofInt(16))
                .putSetting("audio.master", SettingValue.ofDouble(1.0)).build();

        ProfileComparator.ProfileComparison cmp = ProfileComparator.compareProfiles(a, b, bridge.settingRegistry(), Set.of(SettingCategory.VIDEO));
        assertEquals(1, cmp.settingDiffs().size());
        assertEquals(ProfileComparator.DiffType.DIFFERENT, cmp.settingDiffs().get(0).diffType());
    }
}
