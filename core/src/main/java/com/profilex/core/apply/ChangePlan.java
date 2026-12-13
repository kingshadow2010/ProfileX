package com.profilex.core.apply;

import com.profilex.core.profile.ApplyRequirement;
import com.profilex.core.profile.ResourcePackEntry;
import com.profilex.core.profile.SettingCategory;
import com.profilex.core.profile.SettingValue;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Immutable preview of all changes, warnings, conflicts, and requirements
 * computed before modifying any Minecraft setting.
 */
public record ChangePlan(
        UUID profileId,
        String profileName,
        String profileMinecraftVersion,
        String currentMinecraftVersion,
        Set<SettingCategory> selectedCategories,
        List<ChangeItem> items,
        List<ResourcePackChange> resourcePackChanges,
        List<String> missingResourcePacks,
        boolean resourcePackOrderWillChange,
        boolean shaderWillChange,
        boolean shaderIntegrationAvailable,
        String missingShaderPack,
        List<String> unavailableAdapters,
        List<KeybindConflict> keybindConflicts,
        List<String> warnings
) {
    public enum ChangeStatus {
        WILL_APPLY,
        UNCHANGED,
        UNSUPPORTED,
        MISSING,
        SKIPPED,
        INVALID
    }

    public record ChangeItem(
            SettingCategory category,
            String settingId,
            String displayName,
            String currentValueDisplay,
            String targetValueDisplay,
            SettingValue targetValue,
            ApplyRequirement requirement,
            ChangeStatus status,
            String reason
    ) {}

    public record ResourcePackChange(
            String packId,
            String displayName,
            boolean currentlyEnabled,
            boolean targetEnabled,
            boolean available,
            boolean required,
            String note
    ) {}

    public record KeybindConflict(
            String bindingDisplay,
            List<String> settingIds,
            List<String> settingDisplayNames
    ) {}

    public long countWillApply() {
        return items.stream().filter(i -> i.status() == ChangeStatus.WILL_APPLY).count();
    }

    public long countUnsupportedOrSkipped() {
        return items.stream().filter(i ->
                i.status() == ChangeStatus.UNSUPPORTED
                        || i.status() == ChangeStatus.MISSING
                        || i.status() == ChangeStatus.SKIPPED
                        || i.status() == ChangeStatus.INVALID).count();
    }

    public boolean requiresResourceReload() {
        return resourcePackOrderWillChange
                || items.stream().anyMatch(i ->
                i.status() == ChangeStatus.WILL_APPLY && i.requirement() == ApplyRequirement.RESOURCE_RELOAD);
    }

    public boolean requiresDisplayReinit() {
        return items.stream().anyMatch(i ->
                i.status() == ChangeStatus.WILL_APPLY && i.requirement() == ApplyRequirement.DISPLAY_REINIT);
    }

    public boolean requiresScreenTransition() {
        return items.stream().anyMatch(i ->
                i.status() == ChangeStatus.WILL_APPLY && i.requirement() == ApplyRequirement.SCREEN_TRANSITION);
    }

    public boolean requiresRestart() {
        return items.stream().anyMatch(i ->
                i.status() == ChangeStatus.WILL_APPLY && i.requirement() == ApplyRequirement.RESTART_REQUIRED);
    }

    public boolean hasAnyPendingChange() {
        return countWillApply() > 0 || resourcePackOrderWillChange || shaderWillChange;
    }

    public boolean hasBlockersOrWarnings() {
        return !missingResourcePacks.isEmpty()
                || missingShaderPack != null
                || !unavailableAdapters.isEmpty()
                || !keybindConflicts.isEmpty()
                || !warnings.isEmpty();
    }
}
