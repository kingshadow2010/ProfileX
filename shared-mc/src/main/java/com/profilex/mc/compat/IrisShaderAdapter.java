package com.profilex.mc.compat;

import com.profilex.core.integration.ThirdPartyAdapter;
import com.profilex.core.profile.AdapterPayload;
import com.profilex.core.profile.ApplyRequirement;
import com.profilex.core.profile.SettingCategory;
import com.profilex.core.profile.SettingType;
import com.profilex.core.profile.SettingValue;
import net.fabricmc.loader.api.FabricLoader;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Optional, verified adapter for Iris Shaders using only IrisApi v0 public config methods
 * (areShadersEnabled / setShadersEnabledAndApply).
 * Does NOT edit iris.properties or mutate private fields; shader pack switching is not
 * exposed by IrisApi v0 and is honestly marked unsupported.
 */
public final class IrisShaderAdapter implements ThirdPartyAdapter {
    public static final String ADAPTER_ID = "iris_api_v0";

    @Override
    public String adapterId() {
        return ADAPTER_ID;
    }

    @Override
    public String modId() {
        return "iris";
    }

    @Override
    public String displayName() {
        return "Iris Shaders (Toggle via IrisApi v0)";
    }

    @Override
    public SettingCategory category() {
        return SettingCategory.THIRD_PARTY;
    }

    @Override
    public int schemaVersion() {
        return 1;
    }

    @Override
    public boolean isAvailable() {
        if (!FabricLoader.getInstance().isModLoaded("iris")) {
            return false;
        }
        try {
            Class.forName("net.irisshaders.iris.api.v0.IrisApi", false, getClass().getClassLoader());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    public ApplyRequirement defaultApplyRequirement() {
        return ApplyRequirement.RESOURCE_RELOAD;
    }

    @Override
    public AdapterPayload capture() {
        Map<String, SettingValue> settings = new LinkedHashMap<>();
        if (isAvailable()) {
            try {
                Object config = getIrisConfig();
                if (config != null) {
                    Method areEnabled = config.getClass().getMethod("areShadersEnabled");
                    boolean enabled = (Boolean) areEnabled.invoke(config);
                    settings.put("shaders_enabled", SettingValue.ofBoolean(enabled));
                }
            } catch (Throwable ignored) {
                // Gracefully omit if Iris version lacks method
            }
        }
        return new AdapterPayload(adapterId(), modId(), schemaVersion(), settings, Map.of());
    }

    @Override
    public List<String> validate(AdapterPayload payload) {
        if (payload == null) {
            return List.of("Iris adapter payload is null");
        }
        List<String> errors = new ArrayList<>();
        SettingValue enabled = payload.settings().get("shaders_enabled");
        if (enabled != null && enabled.type() != SettingType.BOOLEAN) {
            errors.add("shaders_enabled must be BOOLEAN");
        }
        return errors;
    }

    @Override
    public List<PreviewDiff> preview(AdapterPayload current, AdapterPayload target) {
        List<PreviewDiff> diffs = new ArrayList<>();
        if (target == null) return diffs;
        SettingValue curVal = current == null ? null : current.settings().get("shaders_enabled");
        SettingValue tgtVal = target.settings().get("shaders_enabled");
        if (tgtVal != null) {
            diffs.add(new PreviewDiff(
                    "shaders_enabled",
                    "Shaders Enabled",
                    curVal == null ? "<unknown>" : curVal.toDisplayString(),
                    tgtVal.toDisplayString(),
                    ApplyRequirement.RESOURCE_RELOAD,
                    Objects.equals(curVal, tgtVal) ? "Already matches" : "Applies via IrisApi v0"
            ));
        }
        return diffs;
    }

    @Override
    public ApplyOutcome apply(AdapterPayload target) {
        if (!isAvailable()) {
            return new ApplyOutcome(false, List.of(), List.of("Iris is not installed"), false, false, "Iris unavailable");
        }
        SettingValue tgt = target == null ? null : target.settings().get("shaders_enabled");
        if (tgt == null || tgt.type() != SettingType.BOOLEAN) {
            return new ApplyOutcome(true, List.of(), List.of("No shaders_enabled setting in payload"), false, false, null);
        }
        try {
            Object config = getIrisConfig();
            if (config == null) {
                return new ApplyOutcome(false, List.of(), List.of(), false, false, "IrisApi.getConfig() returned null");
            }
            Method setAndApply = config.getClass().getMethod("setShadersEnabledAndApply", boolean.class);
            setAndApply.invoke(config, tgt.asBoolean());
            return new ApplyOutcome(true, List.of("shaders_enabled"), List.of(), true, false, null);
        } catch (Throwable t) {
            return new ApplyOutcome(false, List.of(), List.of(), false, false, "Iris API call failed: " + t.getMessage());
        }
    }

    private static Object getIrisConfig() throws Exception {
        Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
        Object instance = apiClass.getMethod("getInstance").invoke(null);
        return apiClass.getMethod("getConfig").invoke(instance);
    }
}
