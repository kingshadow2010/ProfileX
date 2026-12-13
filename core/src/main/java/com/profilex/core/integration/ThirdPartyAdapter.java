package com.profilex.core.integration;

import com.profilex.core.profile.AdapterPayload;
import com.profilex.core.profile.ApplyRequirement;
import com.profilex.core.profile.SettingCategory;
import com.profilex.core.profile.SettingValue;

import java.util.List;
import java.util.Map;

/**
 * Extensible integration contract for optional third-party mods.
 * Implementations must use verified public APIs or reviewed adapters and
 * must never blindly copy or delete arbitrary files in .minecraft/config.
 */
public interface ThirdPartyAdapter {

    record PreviewDiff(
            String key,
            String displayName,
            String currentValue,
            String targetValue,
            ApplyRequirement requirement,
            String note
    ) {}

    record ApplyOutcome(
            boolean success,
            List<String> appliedKeys,
            List<String> skippedReasons,
            boolean requiresReload,
            boolean requiresRestart,
            String errorMessage
    ) {}

    String adapterId();

    String modId();

    String displayName();

    SettingCategory category();

    int schemaVersion();

    boolean isAvailable();

    ApplyRequirement defaultApplyRequirement();

    AdapterPayload capture();

    List<String> validate(AdapterPayload payload);

    List<PreviewDiff> preview(AdapterPayload current, AdapterPayload target);

    ApplyOutcome apply(AdapterPayload target);

    default Map<String, SettingValue> flattenForDisplay(AdapterPayload payload) {
        return payload == null ? Map.of() : payload.settings();
    }
}
