package com.profilex.core;

import com.profilex.core.apply.ApplyEngine;
import com.profilex.core.apply.ApplyReport;
import com.profilex.core.apply.PlatformSettingsBridge;
import com.profilex.core.backup.BackupManager;
import com.profilex.core.capture.SettingDefinition;
import com.profilex.core.capture.SettingRegistry;
import com.profilex.core.capture.SettingsSnapshot;
import com.profilex.core.integration.AdapterRegistry;
import com.profilex.core.profile.ApplyRequirement;
import com.profilex.core.profile.Profile;
import com.profilex.core.profile.ResourcePackEntry;
import com.profilex.core.profile.SettingCategory;
import com.profilex.core.profile.SettingValue;
import com.profilex.core.profile.ShaderProfileData;
import com.profilex.core.storage.ImportExportService;
import com.profilex.core.storage.ModSettingsStore;
import com.profilex.core.storage.ProfileRepository;
import com.profilex.core.util.SafePathResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class ResourcePackAndCollisionTest {

    private static final class PackBridge implements PlatformSettingsBridge {
        final SettingRegistry registry = new SettingRegistry();
        final AdapterRegistry adapters = new AdapterRegistry();
        final List<ResourcePackEntry> livePacks = new ArrayList<>();
        final List<ResourcePackEntry> availablePacks = new ArrayList<>();

        PackBridge() {
            registry.register(SettingDefinition.integer("video.render_distance", SettingCategory.VIDEO, "Render Distance", ApplyRequirement.IMMEDIATE, 2, 32));
            ResourcePackEntry vanilla = new ResourcePackEntry("vanilla", "Default", true, 0, true);
            ResourcePackEntry packA = new ResourcePackEntry("file/PackA.zip", "Pack A", false, 1, false);
            ResourcePackEntry packB = new ResourcePackEntry("file/PackB.zip", "Pack B", false, 2, false);
            livePacks.add(vanilla);
            availablePacks.add(vanilla);
            availablePacks.add(packA);
            availablePacks.add(packB);
        }

        @Override public String minecraftVersion() { return "1.21.11"; }
        @Override public String modLoaderDescription() { return "fabric-loader:0.18.4"; }
        @Override public SettingRegistry settingRegistry() { return registry; }
        @Override public AdapterRegistry adapterRegistry() { return adapters; }

        @Override
        public SettingsSnapshot captureCurrentSnapshot() {
            return new SettingsSnapshot(Instant.now(), "1.21.11", Map.of(), livePacks, availablePacks, null, Map.of(), List.of());
        }

        @Override
        public SettingsSnapshot captureCategories(Set<SettingCategory> categories) {
            return captureCurrentSnapshot();
        }

        @Override
        public SingleSettingApplyResult applySetting(String settingId, SettingValue targetValue) {
            return SingleSettingApplyResult.ok();
        }

        @Override
        public ResourcePackApplyResult applyResourcePacks(List<ResourcePackEntry> desiredPacks, boolean skipMissing) {
            List<String> applied = new ArrayList<>();
            List<String> skipped = new ArrayList<>();
            List<ResourcePackEntry> next = new ArrayList<>();
            for (ResourcePackEntry e : desiredPacks) {
                if (!e.enabled()) continue;
                boolean exists = availablePacks.stream().anyMatch(a -> a.id().equals(e.id()));
                if (!exists) {
                    skipped.add(e.id());
                    if (!skipMissing) {
                        return new ResourcePackApplyResult(false, List.of(), skipped, false, "Missing pack");
                    }
                } else {
                    next.add(e);
                    applied.add(e.id());
                }
            }
            livePacks.clear();
            livePacks.addAll(next);
            return new ResourcePackApplyResult(true, applied, skipped, true, "Applied");
        }

        @Override public SingleSettingApplyResult applyShaderData(ShaderProfileData shaderData) { return SingleSettingApplyResult.fail("Unsupported"); }
        @Override public boolean isShaderIntegrationSupported() { return false; }
        @Override public boolean isShaderPackAvailable(String packName) { return false; }
        @Override public void saveAndRefreshClientState() {}
        @Override public CompletableFuture<Boolean> reloadResourcesIfNeeded(boolean packsChanged) { return CompletableFuture.completedFuture(true); }
        @Override public <T> CompletableFuture<T> runOnClientThread(Callable<T> action) {
            try { return CompletableFuture.completedFuture(action.call()); } catch (Exception e) { return CompletableFuture.failedFuture(e); }
        }
    }

    @Test
    void cancelsWhenMissingPacksNotSkippedAndAppliesOrderWhenSkipped(@TempDir Path tempDir) throws Exception {
        PackBridge bridge = new PackBridge();
        SafePathResolver paths = new SafePathResolver(tempDir);
        ProfileRepository repo = new ProfileRepository(paths);
        ApplyEngine engine = new ApplyEngine(bridge, new BackupManager(paths), repo, new ModSettingsStore(paths));

        Profile profile = Profile.builder()
                .name("Packs Order")
                .includeCategory(SettingCategory.RESOURCE_PACKS)
                .resourcePacks(List.of(
                        new ResourcePackEntry("vanilla", "Default", true, 0, true),
                        new ResourcePackEntry("file/Missing.zip", "Missing", true, 1, false),
                        new ResourcePackEntry("file/PackB.zip", "Pack B", true, 2, false),
                        new ResourcePackEntry("file/PackA.zip", "Pack A", true, 3, false)
                ))
                .build();
        repo.save(profile);

        // Cancel if skipMissingResourcePacks == false
        ApplyReport cancelled = engine.applyProfile(profile, new ApplyEngine.ApplyOptions(
                Set.of(SettingCategory.RESOURCE_PACKS), false, true, true)).get();
        assertEquals(ApplyReport.ApplyStatus.CANCELLED, cancelled.status());
        assertEquals(1, bridge.livePacks.size()); // untouched

        // Skip missing packs and preserve exact order: vanilla, PackB, PackA
        ApplyReport applied = engine.applyProfile(profile, new ApplyEngine.ApplyOptions(
                Set.of(SettingCategory.RESOURCE_PACKS), true, true, true)).get();
        assertEquals(ApplyReport.ApplyStatus.PARTIAL_SUCCESS, applied.status());
        assertEquals(List.of("vanilla", "file/PackB.zip", "file/PackA.zip"),
                bridge.livePacks.stream().map(ResourcePackEntry::id).toList());
        assertEquals(List.of("file/Missing.zip"), applied.skippedResourcePacks());
    }

    @Test
    void importCollisionReplaceAndCancel(@TempDir Path tempDir) throws Exception {
        PackBridge bridge = new PackBridge();
        SafePathResolver paths = new SafePathResolver(tempDir);
        ProfileRepository repo = new ProfileRepository(paths);
        ImportExportService ies = new ImportExportService(paths);

        Profile original = Profile.builder()
                .name("Original")
                .includeCategory(SettingCategory.VIDEO)
                .putSetting("video.render_distance", SettingValue.ofInt(10))
                .build();
        repo.save(original);

        Profile updatedCopy = original.toBuilder()
                .name("Updated Remote")
                .putSetting("video.render_distance", SettingValue.ofInt(22))
                .build();
        Path exported = ies.exportJson(updatedCopy, tempDir.resolve("remote.profilex.json"));

        ImportExportService.ImportPreview preview = ies.inspectImport(
                exported, repo, bridge.settingRegistry(), bridge.adapterRegistry());
        assertTrue(preview.duplicateUuid());

        // Cancel leaves original untouched
        assertEquals(Optional.empty(), ies.commitImport(preview, ImportExportService.CollisionResolution.CANCEL, repo));
        assertEquals(SettingValue.ofInt(10), repo.findById(original.id()).orElseThrow().settings().get("video.render_distance"));

        // Replace overwrites by UUID cleanly
        Profile replaced = ies.commitImport(preview, ImportExportService.CollisionResolution.REPLACE_EXISTING, repo).orElseThrow();
        assertEquals(original.id(), replaced.id());
        assertEquals(SettingValue.ofInt(22), repo.findById(original.id()).orElseThrow().settings().get("video.render_distance"));
    }
}
