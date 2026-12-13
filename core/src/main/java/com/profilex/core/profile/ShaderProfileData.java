package com.profilex.core.profile;

import com.google.gson.JsonElement;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Optional shader pack selection and option state.
 */
public final class ShaderProfileData {
    private boolean enabled;
    private String packName;
    private Map<String, String> options;
    private Map<String, JsonElement> unknownFields;

    public ShaderProfileData(boolean enabled, String packName, Map<String, String> options) {
        this(enabled, packName, options, Map.of());
    }

    public ShaderProfileData(
            boolean enabled,
            String packName,
            Map<String, String> options,
            Map<String, JsonElement> unknownFields) {
        this.enabled = enabled;
        this.packName = packName == null ? "" : packName;
        this.options = options == null ? new LinkedHashMap<>() : new LinkedHashMap<>(options);
        this.unknownFields = unknownFields == null ? new LinkedHashMap<>() : deepCopyMap(unknownFields);
    }

    public boolean enabled() {
        return enabled;
    }

    public String packName() {
        return packName;
    }

    public Map<String, String> options() {
        return Collections.unmodifiableMap(options);
    }

    public Map<String, JsonElement> unknownFields() {
        return Collections.unmodifiableMap(unknownFields);
    }

    public ShaderProfileData copy() {
        return new ShaderProfileData(enabled, packName, options, unknownFields);
    }

    private static Map<String, JsonElement> deepCopyMap(Map<String, JsonElement> source) {
        Map<String, JsonElement> out = new LinkedHashMap<>();
        source.forEach((k, v) -> out.put(k, v == null ? null : v.deepCopy()));
        return out;
    }
}
