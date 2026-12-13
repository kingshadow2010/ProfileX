package com.profilex.core.capture;

import com.profilex.core.profile.AdapterPayload;
import com.profilex.core.profile.ResourcePackEntry;
import com.profilex.core.profile.SettingValue;
import com.profilex.core.profile.ShaderProfileData;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Immutable snapshot of the current live game configuration at a point in time.
 */
public final class SettingsSnapshot {
    private final Instant capturedAt;
    private final String minecraftVersion;
    private final Map<String, SettingValue> settings;
    private final List<ResourcePackEntry> resourcePacks;
    private final List<ResourcePackEntry> availableResourcePacks;
    private final ShaderProfileData shaderData;
    private final Map<String, AdapterPayload> adapterPayloads;
    private final List<String> warnings;

    public SettingsSnapshot(
            Instant capturedAt,
            String minecraftVersion,
            Map<String, SettingValue> settings,
            List<ResourcePackEntry> resourcePacks,
            List<ResourcePackEntry> availableResourcePacks,
            ShaderProfileData shaderData,
            Map<String, AdapterPayload> adapterPayloads,
            List<String> warnings) {
        this.capturedAt = capturedAt == null ? Instant.now() : capturedAt;
        this.minecraftVersion = minecraftVersion == null ? "unknown" : minecraftVersion;
        this.settings = settings == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(settings));
        this.resourcePacks = resourcePacks == null ? List.of() : List.copyOf(resourcePacks);
        this.availableResourcePacks = availableResourcePacks == null ? List.of() : List.copyOf(availableResourcePacks);
        this.shaderData = shaderData == null ? null : shaderData.copy();
        Map<String, AdapterPayload> copiedAdapters = new LinkedHashMap<>();
        if (adapterPayloads != null) {
            adapterPayloads.forEach((k, v) -> copiedAdapters.put(k, v.copy()));
        }
        this.adapterPayloads = Collections.unmodifiableMap(copiedAdapters);
        this.warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }

    public Instant capturedAt() {
        return capturedAt;
    }

    public String minecraftVersion() {
        return minecraftVersion;
    }

    public Map<String, SettingValue> settings() {
        return settings;
    }

    public List<ResourcePackEntry> resourcePacks() {
        return resourcePacks;
    }

    public List<ResourcePackEntry> availableResourcePacks() {
        return availableResourcePacks;
    }

    public ShaderProfileData shaderData() {
        return shaderData;
    }

    public Map<String, AdapterPayload> adapterPayloads() {
        return adapterPayloads;
    }

    public List<String> warnings() {
        return warnings;
    }
}
