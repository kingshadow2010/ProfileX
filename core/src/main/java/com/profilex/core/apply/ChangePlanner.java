package com.profilex.core.apply;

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
import com.profilex.core.profile.SettingType;
import com.profilex.core.profile.SettingValue;
import com.profilex.core.profile.ShaderProfileData;
import com.profilex.core.storage.ProfileMigrator;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Pure, side-effect-free planner that builds a {@link ChangePlan} from a target profile
 * and a live {@link SettingsSnapshot}.
 */
public final class ChangePlanner {

    private ChangePlanner() {}

    public static ChangePlan buildPlan(
            Profile profile,
            SettingsSnapshot current,
            Set<SettingCategory> selectedCategories,
            SettingRegistry registry,
            AdapterRegistry adapters,
            boolean shaderSupported,
            java.util.function.Predicate<String> shaderPackExists) {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(current, "current");
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(adapters, "adapters");

        EnumSet<SettingCategory> effectiveCategories = EnumSet.noneOf(SettingCategory.class);
        if (selectedCategories == null || selectedCategories.isEmpty()) {
            effectiveCategories.addAll(profile.includedCategories());
        } else {
            for (SettingCategory c : selectedCategories) {
                if (profile.includedCategories().contains(c)) {
                    effectiveCategories.add(c);
                }
            }
        }

        List<ChangePlan.ChangeItem> items = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        if (!"unknown".equals(profile.minecraftVersion())
                && !current.minecraftVersion().equals(profile.minecraftVersion())) {
            warnings.add("Profile was saved on Minecraft " + profile.minecraftVersion()
                    + " (current: " + current.minecraftVersion()
                    + "). Compatible settings will be mapped; unsupported ones will be skipped.");
        }

        // Track resulting keybinds to detect conflicts (existing + planned changes)
        Map<String, SettingValue> resultingSettings = new LinkedHashMap<>(current.settings());

        for (Map.Entry<String, SettingValue> entry : profile.settings().entrySet()) {
            String rawId = entry.getKey();
            String canonicalId = ProfileMigrator.resolveCanonicalSettingId(rawId);
            SettingValue targetValue = entry.getValue();

            Optional<SettingDefinition> defOpt = registry.find(canonicalId);
            SettingCategory category = defOpt.map(SettingDefinition::category)
                    .orElseGet(() -> SettingRegistry.inferCategoryFromId(canonicalId));

            if (!effectiveCategories.contains(category)) {
                continue;
            }

            SettingValue currentVal = current.settings().get(canonicalId);
            String currentDisplay = currentVal == null ? "<unset>" : currentVal.toDisplayString();
            String targetDisplay = targetValue == null ? "<unset>" : targetValue.toDisplayString();

            if (defOpt.isEmpty()) {
                items.add(new ChangePlan.ChangeItem(
                        category,
                        canonicalId,
                        canonicalId,
                        currentDisplay,
                        targetDisplay,
                        targetValue,
                        ApplyRequirement.IMMEDIATE,
                        category == SettingCategory.CONTROLS
                                ? ChangePlan.ChangeStatus.MISSING
                                : ChangePlan.ChangeStatus.UNSUPPORTED,
                        "Setting '" + canonicalId + "' is not available on Minecraft " + current.minecraftVersion()
                ));
                continue;
            }

            SettingDefinition def = defOpt.get();
            Optional<String> validationErr = def.validate(targetValue);
            if (validationErr.isPresent()) {
                items.add(new ChangePlan.ChangeItem(
                        category,
                        canonicalId,
                        def.displayName(),
                        currentDisplay,
                        targetDisplay,
                        targetValue,
                        def.applyRequirement(),
                        ChangePlan.ChangeStatus.INVALID,
                        validationErr.get()
                ));
                continue;
            }

            if (Objects.equals(currentVal, targetValue)) {
                items.add(new ChangePlan.ChangeItem(
                        category,
                        canonicalId,
                        def.displayName(),
                        currentDisplay,
                        targetDisplay,
                        targetValue,
                        def.applyRequirement(),
                        ChangePlan.ChangeStatus.UNCHANGED,
                        "Already matches target"
                ));
            } else {
                items.add(new ChangePlan.ChangeItem(
                        category,
                        canonicalId,
                        def.displayName(),
                        currentDisplay,
                        targetDisplay,
                        targetValue,
                        def.applyRequirement(),
                        ChangePlan.ChangeStatus.WILL_APPLY,
                        def.applyRequirement() == ApplyRequirement.IMMEDIATE
                                ? "Ready"
                                : "Requires " + def.applyRequirement().id().replace('_', ' ')
                ));
                resultingSettings.put(canonicalId, targetValue);
            }
        }

        // Keybind conflict detection (when Controls category is selected)
        List<ChangePlan.KeybindConflict> conflicts = new ArrayList<>();
        if (effectiveCategories.contains(SettingCategory.CONTROLS)) {
            conflicts.addAll(detectKeybindConflicts(resultingSettings, registry));
            if (!conflicts.isEmpty()) {
                warnings.add(conflicts.size() + " keybinding conflict(s) detected; ProfileX will not silently unbind other keys.");
            }
        }

        // Resource packs
        List<ChangePlan.ResourcePackChange> rpChanges = new ArrayList<>();
        List<String> missingPacks = new ArrayList<>();
        boolean rpOrderChanged = false;

        if (effectiveCategories.contains(SettingCategory.RESOURCE_PACKS)) {
            Map<String, ResourcePackEntry> availableById = new LinkedHashMap<>();
            for (ResourcePackEntry avail : current.availableResourcePacks()) {
                availableById.put(avail.id(), avail);
            }
            Set<String> currentlyEnabledIds = current.resourcePacks().stream()
                    .filter(ResourcePackEntry::enabled)
                    .map(ResourcePackEntry::id)
                    .collect(Collectors.toSet());
            List<String> currentOrder = current.resourcePacks().stream()
                    .filter(ResourcePackEntry::enabled)
                    .map(ResourcePackEntry::id)
                    .toList();

            List<String> targetAvailableOrder = new ArrayList<>();
            for (ResourcePackEntry targetPack : profile.resourcePacks()) {
                boolean available = availableById.isEmpty()
                        ? currentlyEnabledIds.contains(targetPack.id())
                        : availableById.containsKey(targetPack.id());
                boolean curEnabled = currentlyEnabledIds.contains(targetPack.id());
                if (!available && targetPack.enabled()) {
                    missingPacks.add(targetPack.id());
                    rpChanges.add(new ChangePlan.ResourcePackChange(
                            targetPack.id(),
                            targetPack.displayName(),
                            curEnabled,
                            true,
                            false,
                            targetPack.required(),
                            "Missing pack (will be skipped)"
                    ));
                } else {
                    if (targetPack.enabled()) {
                        targetAvailableOrder.add(targetPack.id());
                    }
                    rpChanges.add(new ChangePlan.ResourcePackChange(
                            targetPack.id(),
                            targetPack.displayName(),
                            curEnabled,
                            targetPack.enabled(),
                            true,
                            targetPack.required(),
                            curEnabled == targetPack.enabled() ? "Order/keep" : (targetPack.enabled() ? "Enable" : "Disable")
                    ));
                }
            }
            rpOrderChanged = !currentOrder.equals(targetAvailableOrder);
            if (!missingPacks.isEmpty()) {
                warnings.add("Missing resource pack(s): " + String.join(", ", missingPacks));
            }
        }

        // Shaders
        boolean shaderWillChange = false;
        String missingShaderPack = null;
        if (effectiveCategories.contains(SettingCategory.SHADERS) && profile.shaderData() != null) {
            ShaderProfileData targetShader = profile.shaderData();
            if (!shaderSupported) {
                warnings.add("Shader integration is unavailable in this environment; shader settings will be skipped.");
            } else {
                if (targetShader.enabled() && !targetShader.packName().isBlank()
                        && shaderPackExists != null && !shaderPackExists.test(targetShader.packName())) {
                    missingShaderPack = targetShader.packName();
                    warnings.add("Missing shader pack: " + missingShaderPack);
                } else {
                    ShaderProfileData currentShader = current.shaderData();
                    shaderWillChange = currentShader == null
                            || currentShader.enabled() != targetShader.enabled()
                            || !Objects.equals(currentShader.packName(), targetShader.packName())
                            || !Objects.equals(currentShader.options(), targetShader.options());
                }
            }
        }

        // Third-party adapters
        List<String> unavailableAdapters = new ArrayList<>();
        if (effectiveCategories.contains(SettingCategory.THIRD_PARTY)) {
            for (AdapterPayload payload : profile.adapterPayloads().values()) {
                Optional<ThirdPartyAdapter> adapterOpt = adapters.find(payload.adapterId());
                if (adapterOpt.isEmpty() || !adapterOpt.get().isAvailable()) {
                    unavailableAdapters.add(payload.adapterId() + " (" + payload.modId() + ")");
                    items.add(new ChangePlan.ChangeItem(
                            SettingCategory.THIRD_PARTY,
                            "adapter." + payload.adapterId(),
                            payload.modId() + " integration",
                            "<unavailable>",
                            payload.settings().size() + " setting(s)",
                            null,
                            ApplyRequirement.IMMEDIATE,
                            ChangePlan.ChangeStatus.SKIPPED,
                            "Mod '" + payload.modId() + "' is not installed or adapter is unavailable"
                    ));
                } else {
                    ThirdPartyAdapter adapter = adapterOpt.get();
                    List<String> errors = adapter.validate(payload);
                    if (!errors.isEmpty()) {
                        items.add(new ChangePlan.ChangeItem(
                                SettingCategory.THIRD_PARTY,
                                "adapter." + payload.adapterId(),
                                adapter.displayName(),
                                "-",
                                "-",
                                null,
                                adapter.defaultApplyRequirement(),
                                ChangePlan.ChangeStatus.INVALID,
                                String.join("; ", errors)
                        ));
                    } else {
                        AdapterPayload currentPayload = current.adapterPayloads().get(payload.adapterId());
                        for (ThirdPartyAdapter.PreviewDiff diff : adapter.preview(currentPayload, payload)) {
                            boolean unchanged = Objects.equals(diff.currentValue(), diff.targetValue());
                            items.add(new ChangePlan.ChangeItem(
                                    SettingCategory.THIRD_PARTY,
                                    "adapter." + payload.adapterId() + "." + diff.key(),
                                    adapter.displayName() + ": " + diff.displayName(),
                                    diff.currentValue(),
                                    diff.targetValue(),
                                    null,
                                    diff.requirement(),
                                    unchanged ? ChangePlan.ChangeStatus.UNCHANGED : ChangePlan.ChangeStatus.WILL_APPLY,
                                    diff.note()
                            ));
                        }
                    }
                }
            }
            if (!unavailableAdapters.isEmpty()) {
                warnings.add("Unavailable mod integration(s): " + String.join(", ", unavailableAdapters));
            }
        }

        return new ChangePlan(
                profile.id(),
                profile.name(),
                profile.minecraftVersion(),
                current.minecraftVersion(),
                EnumSet.copyOf(effectiveCategories),
                List.copyOf(items),
                List.copyOf(rpChanges),
                List.copyOf(missingPacks),
                rpOrderChanged,
                shaderWillChange,
                shaderSupported,
                missingShaderPack,
                List.copyOf(unavailableAdapters),
                List.copyOf(conflicts),
                List.copyOf(warnings)
        );
    }

    public static List<ChangePlan.KeybindConflict> detectKeybindConflicts(
            Map<String, SettingValue> settings,
            SettingRegistry registry) {
        Map<String, List<String>> byBinding = new LinkedHashMap<>();
        for (Map.Entry<String, SettingValue> e : settings.entrySet()) {
            SettingValue val = e.getValue();
            if (val == null || val.type() != SettingType.KEYBIND) continue;
            SettingValue.KeybindData kb = val.asKeybind();
            if (kb.code() == -1) continue; // Unbound keys never conflict
            String sig = kb.inputType() + ":" + kb.code() + ":" + String.join("+", kb.modifiers());
            byBinding.computeIfAbsent(sig, k -> new ArrayList<>()).add(e.getKey());
        }
        List<ChangePlan.KeybindConflict> conflicts = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : byBinding.entrySet()) {
            if (e.getValue().size() > 1) {
                SettingValue sample = settings.get(e.getValue().get(0));
                String display = sample.asKeybind().toDisplayString();
                List<String> names = e.getValue().stream()
                        .map(id -> registry.find(id).map(SettingDefinition::displayName).orElse(id))
                        .toList();
                conflicts.add(new ChangePlan.KeybindConflict(display, List.copyOf(e.getValue()), names));
            }
        }
        return conflicts;
    }
}
