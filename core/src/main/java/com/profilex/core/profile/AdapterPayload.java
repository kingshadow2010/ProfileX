package com.profilex.core.profile;

import com.google.gson.JsonElement;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Versioned payload captured by a third-party mod adapter.
 * Preserved intact even when the corresponding mod is absent.
 */
public final class AdapterPayload {
    private final String adapterId;
    private final String modId;
    private final int schemaVersion;
    private final Map<String, SettingValue> settings;
    private final Map<String, JsonElement> extraData;

    public AdapterPayload(
            String adapterId,
            String modId,
            int schemaVersion,
            Map<String, SettingValue> settings,
            Map<String, JsonElement> extraData) {
        this.adapterId = Objects.requireNonNull(adapterId, "adapterId");
        this.modId = Objects.requireNonNull(modId, "modId");
        this.schemaVersion = schemaVersion;
        this.settings = settings == null ? new LinkedHashMap<>() : new LinkedHashMap<>(settings);
        this.extraData = extraData == null ? new LinkedHashMap<>() : deepCopyMap(extraData);
    }

    public String adapterId() {
        return adapterId;
    }

    public String modId() {
        return modId;
    }

    public int schemaVersion() {
        return schemaVersion;
    }

    public Map<String, SettingValue> settings() {
        return Collections.unmodifiableMap(settings);
    }

    public Map<String, JsonElement> extraData() {
        return Collections.unmodifiableMap(extraData);
    }

    public AdapterPayload copy() {
        return new AdapterPayload(adapterId, modId, schemaVersion, settings, extraData);
    }

    private static Map<String, JsonElement> deepCopyMap(Map<String, JsonElement> source) {
        Map<String, JsonElement> out = new LinkedHashMap<>();
        source.forEach((k, v) -> out.put(k, v == null ? null : v.deepCopy()));
        return out;
    }
}
