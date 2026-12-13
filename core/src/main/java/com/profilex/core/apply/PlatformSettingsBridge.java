package com.profilex.core.apply;

import com.profilex.core.capture.SettingRegistry;
import com.profilex.core.capture.SettingsSnapshot;
import com.profilex.core.integration.AdapterRegistry;
import com.profilex.core.profile.ResourcePackEntry;
import com.profilex.core.profile.SettingCategory;
import com.profilex.core.profile.SettingValue;
import com.profilex.core.profile.ShaderProfileData;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Abstraction over Minecraft-version-specific option, keybind, resource pack,
 * and UI refresh APIs. All mutating methods must run on the Minecraft client thread.
 */
public interface PlatformSettingsBridge {

    record SingleSettingApplyResult(boolean success, String message) {
        public static SingleSettingApplyResult ok() {
            return new SingleSettingApplyResult(true, "Applied");
        }

        public static SingleSettingApplyResult fail(String reason) {
            return new SingleSettingApplyResult(false, reason == null ? "Failed" : reason);
        }
    }

    record ResourcePackApplyResult(
            boolean success,
            List<String> appliedIds,
            List<String> skippedIds,
            boolean reloadTriggered,
            String message
    ) {}

    String minecraftVersion();

    String modLoaderDescription();

    SettingRegistry settingRegistry();

    AdapterRegistry adapterRegistry();

    SettingsSnapshot captureCurrentSnapshot();

    /**
     * Captures a new profile from the current live settings for the selected categories.
     */
    SettingsSnapshot captureCategories(Set<SettingCategory> categories);

    SingleSettingApplyResult applySetting(String settingId, SettingValue targetValue);

    /**
     * Applies resource pack selection and order, preserving required/server-controlled packs.
     */
    ResourcePackApplyResult applyResourcePacks(List<ResourcePackEntry> desiredPacks, boolean skipMissing);

    /**
     * Applies shader pack state if a verified shader adapter is available.
     */
    SingleSettingApplyResult applyShaderData(ShaderProfileData shaderData);

    boolean isShaderIntegrationSupported();

    boolean isShaderPackAvailable(String packName);

    /**
     * Flushes GameOptions to disk (options.txt) and refreshes Controls/Options state.
     */
    void saveAndRefreshClientState();

    /**
     * Triggers an asynchronous resource reload if needed, returning a future that completes
     * when the reload finishes or fails.
     */
    CompletableFuture<Boolean> reloadResourcesIfNeeded(boolean packsChanged);

    /**
     * Schedules work on the Minecraft client thread. If already on the client thread, runs immediately.
     */
    <T> CompletableFuture<T> runOnClientThread(java.util.concurrent.Callable<T> action);
}
