package com.profilex.core.profile;

import com.google.gson.JsonElement;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Versioned configuration profile model.
 * Identity is strictly by UUID; profile names may be duplicated or renamed freely.
 */
public final class Profile {
    public static final int CURRENT_SCHEMA_VERSION = 1;

    private final UUID id;
    private String name;
    private String description;
    private String notes;
    private String category;
    private final List<String> tags;
    private boolean favorite;
    private int schemaVersion;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant lastAppliedAt;
    private String minecraftVersion;
    private String modLoader;
    private String profilexVersion;
    private final EnumSet<SettingCategory> includedCategories;
    private final Map<String, SettingValue> settings;
    private final List<ResourcePackEntry> resourcePacks;
    private ShaderProfileData shaderData;
    private final Map<String, AdapterPayload> adapterPayloads;
    private final Map<String, JsonElement> unknownFields;

    private Profile(Builder builder) {
        this.id = builder.id != null ? builder.id : UUID.randomUUID();
        this.name = normalizeName(builder.name);
        this.description = builder.description == null ? "" : builder.description.trim();
        this.notes = builder.notes == null ? "" : builder.notes;
        this.category = builder.category == null ? "Custom" : builder.category.trim();
        this.tags = normalizeTags(builder.tags);
        this.favorite = builder.favorite;
        this.schemaVersion = builder.schemaVersion > 0 ? builder.schemaVersion : CURRENT_SCHEMA_VERSION;
        Instant now = Instant.now();
        this.createdAt = builder.createdAt != null ? builder.createdAt : now;
        this.updatedAt = builder.updatedAt != null ? builder.updatedAt : this.createdAt;
        this.lastAppliedAt = builder.lastAppliedAt;
        this.minecraftVersion = builder.minecraftVersion == null ? "unknown" : builder.minecraftVersion;
        this.modLoader = builder.modLoader == null ? "fabric" : builder.modLoader;
        this.profilexVersion = builder.profilexVersion == null ? "1.0.0" : builder.profilexVersion;
        this.includedCategories = builder.includedCategories.isEmpty()
                ? EnumSet.noneOf(SettingCategory.class)
                : EnumSet.copyOf(builder.includedCategories);
        this.settings = new LinkedHashMap<>(builder.settings);
        this.resourcePacks = new ArrayList<>(builder.resourcePacks);
        this.shaderData = builder.shaderData == null ? null : builder.shaderData.copy();
        this.adapterPayloads = new LinkedHashMap<>();
        builder.adapterPayloads.forEach((k, v) -> this.adapterPayloads.put(k, v.copy()));
        this.unknownFields = new LinkedHashMap<>();
        builder.unknownFields.forEach((k, v) -> this.unknownFields.put(k, v == null ? null : v.deepCopy()));
    }

    public static Builder builder() {
        return new Builder();
    }

    public Builder toBuilder() {
        return new Builder(this);
    }

    public Profile duplicate(String newName) {
        Instant now = Instant.now();
        return toBuilder()
                .id(UUID.randomUUID())
                .name(newName)
                .createdAt(now)
                .updatedAt(now)
                .lastAppliedAt(null)
                .build();
    }

    public UUID id() {
        return id;
    }

    public String name() {
        return name;
    }

    public void setName(String name) {
        this.name = normalizeName(name);
        touch();
    }

    public String description() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description == null ? "" : description.trim();
        touch();
    }

    public String notes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes == null ? "" : notes;
        touch();
    }

    public String category() {
        return category;
    }

    public void setCategory(String category) {
        this.category = (category == null || category.isBlank()) ? "Custom" : category.trim();
        touch();
    }

    public List<String> tags() {
        return Collections.unmodifiableList(tags);
    }

    public void setTags(List<String> newTags) {
        this.tags.clear();
        this.tags.addAll(normalizeTags(newTags));
        touch();
    }

    public boolean favorite() {
        return favorite;
    }

    public void setFavorite(boolean favorite) {
        this.favorite = favorite;
        touch();
    }

    public int schemaVersion() {
        return schemaVersion;
    }

    public void setSchemaVersion(int schemaVersion) {
        this.schemaVersion = schemaVersion;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    public Instant lastAppliedAt() {
        return lastAppliedAt;
    }

    public void markApplied(Instant when) {
        this.lastAppliedAt = Objects.requireNonNull(when, "when");
    }

    public String minecraftVersion() {
        return minecraftVersion;
    }

    public void setMinecraftVersion(String minecraftVersion) {
        this.minecraftVersion = minecraftVersion == null ? "unknown" : minecraftVersion;
    }

    public String modLoader() {
        return modLoader;
    }

    public void setModLoader(String modLoader) {
        this.modLoader = modLoader == null ? "fabric" : modLoader;
    }

    public String profilexVersion() {
        return profilexVersion;
    }

    public Set<SettingCategory> includedCategories() {
        return Collections.unmodifiableSet(includedCategories);
    }

    public void setIncludedCategories(Set<SettingCategory> categories) {
        this.includedCategories.clear();
        if (categories != null) {
            this.includedCategories.addAll(categories);
        }
        touch();
    }

    public Map<String, SettingValue> settings() {
        return Collections.unmodifiableMap(settings);
    }

    public void putSetting(String id, SettingValue value) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(value, "value");
        this.settings.put(id, value);
    }

    public void removeSetting(String id) {
        this.settings.remove(id);
    }

    public void replaceSettings(Map<String, SettingValue> newSettings) {
        this.settings.clear();
        if (newSettings != null) {
            this.settings.putAll(newSettings);
        }
        touch();
    }

    public List<ResourcePackEntry> resourcePacks() {
        return Collections.unmodifiableList(resourcePacks);
    }

    public void setResourcePacks(List<ResourcePackEntry> packs) {
        this.resourcePacks.clear();
        if (packs != null) {
            this.resourcePacks.addAll(packs);
        }
        touch();
    }

    public ShaderProfileData shaderData() {
        return shaderData;
    }

    public void setShaderData(ShaderProfileData shaderData) {
        this.shaderData = shaderData == null ? null : shaderData.copy();
        touch();
    }

    public Map<String, AdapterPayload> adapterPayloads() {
        return Collections.unmodifiableMap(adapterPayloads);
    }

    public void putAdapterPayload(String adapterId, AdapterPayload payload) {
        Objects.requireNonNull(adapterId, "adapterId");
        Objects.requireNonNull(payload, "payload");
        this.adapterPayloads.put(adapterId, payload.copy());
    }

    public Map<String, JsonElement> unknownFields() {
        return Collections.unmodifiableMap(unknownFields);
    }

    public void touch() {
        this.updatedAt = Instant.now();
    }

    private static String normalizeName(String name) {
        if (name == null || name.isBlank()) {
            return "Untitled Profile";
        }
        String trimmed = name.trim();
        return trimmed.length() > 80 ? trimmed.substring(0, 80) : trimmed;
    }

    private static List<String> normalizeTags(List<String> rawTags) {
        if (rawTags == null || rawTags.isEmpty()) {
            return new ArrayList<>();
        }
        Set<String> deduped = new LinkedHashSet<>();
        for (String tag : rawTags) {
            if (tag != null) {
                String clean = tag.trim();
                if (!clean.isEmpty()) {
                    deduped.add(clean.length() > 32 ? clean.substring(0, 32) : clean);
                }
            }
        }
        return new ArrayList<>(deduped);
    }

    public static final class Builder {
        private UUID id;
        private String name = "New Profile";
        private String description = "";
        private String notes = "";
        private String category = "Custom";
        private List<String> tags = new ArrayList<>();
        private boolean favorite = false;
        private int schemaVersion = CURRENT_SCHEMA_VERSION;
        private Instant createdAt;
        private Instant updatedAt;
        private Instant lastAppliedAt;
        private String minecraftVersion = "unknown";
        private String modLoader = "fabric";
        private String profilexVersion = "1.0.0";
        private final EnumSet<SettingCategory> includedCategories = EnumSet.noneOf(SettingCategory.class);
        private final Map<String, SettingValue> settings = new LinkedHashMap<>();
        private final List<ResourcePackEntry> resourcePacks = new ArrayList<>();
        private ShaderProfileData shaderData;
        private final Map<String, AdapterPayload> adapterPayloads = new LinkedHashMap<>();
        private final Map<String, JsonElement> unknownFields = new LinkedHashMap<>();

        private Builder() {}

        private Builder(Profile source) {
            this.id = source.id;
            this.name = source.name;
            this.description = source.description;
            this.notes = source.notes;
            this.category = source.category;
            this.tags = new ArrayList<>(source.tags);
            this.favorite = source.favorite;
            this.schemaVersion = source.schemaVersion;
            this.createdAt = source.createdAt;
            this.updatedAt = source.updatedAt;
            this.lastAppliedAt = source.lastAppliedAt;
            this.minecraftVersion = source.minecraftVersion;
            this.modLoader = source.modLoader;
            this.profilexVersion = source.profilexVersion;
            this.includedCategories.addAll(source.includedCategories);
            this.settings.putAll(source.settings);
            this.resourcePacks.addAll(source.resourcePacks);
            this.shaderData = source.shaderData == null ? null : source.shaderData.copy();
            source.adapterPayloads.forEach((k, v) -> this.adapterPayloads.put(k, v.copy()));
            source.unknownFields.forEach((k, v) -> this.unknownFields.put(k, v == null ? null : v.deepCopy()));
        }

        public Builder id(UUID id) {
            this.id = id;
            return this;
        }

        public Builder name(String name) {
            this.name = name;
            return this;
        }

        public Builder description(String description) {
            this.description = description;
            return this;
        }

        public Builder notes(String notes) {
            this.notes = notes;
            return this;
        }

        public Builder category(String category) {
            this.category = category;
            return this;
        }

        public Builder tags(List<String> tags) {
            this.tags = tags == null ? new ArrayList<>() : new ArrayList<>(tags);
            return this;
        }

        public Builder favorite(boolean favorite) {
            this.favorite = favorite;
            return this;
        }

        public Builder schemaVersion(int schemaVersion) {
            this.schemaVersion = schemaVersion;
            return this;
        }

        public Builder createdAt(Instant createdAt) {
            this.createdAt = createdAt;
            return this;
        }

        public Builder updatedAt(Instant updatedAt) {
            this.updatedAt = updatedAt;
            return this;
        }

        public Builder lastAppliedAt(Instant lastAppliedAt) {
            this.lastAppliedAt = lastAppliedAt;
            return this;
        }

        public Builder minecraftVersion(String minecraftVersion) {
            this.minecraftVersion = minecraftVersion;
            return this;
        }

        public Builder modLoader(String modLoader) {
            this.modLoader = modLoader;
            return this;
        }

        public Builder profilexVersion(String profilexVersion) {
            this.profilexVersion = profilexVersion;
            return this;
        }

        public Builder includedCategories(Set<SettingCategory> categories) {
            this.includedCategories.clear();
            if (categories != null) {
                this.includedCategories.addAll(categories);
            }
            return this;
        }

        public Builder includeCategory(SettingCategory category) {
            this.includedCategories.add(category);
            return this;
        }

        public Builder settings(Map<String, SettingValue> settings) {
            this.settings.clear();
            if (settings != null) {
                this.settings.putAll(settings);
            }
            return this;
        }

        public Builder putSetting(String id, SettingValue value) {
            this.settings.put(id, value);
            return this;
        }

        public Builder resourcePacks(List<ResourcePackEntry> packs) {
            this.resourcePacks.clear();
            if (packs != null) {
                this.resourcePacks.addAll(packs);
            }
            return this;
        }

        public Builder shaderData(ShaderProfileData shaderData) {
            this.shaderData = shaderData;
            return this;
        }

        public Builder adapterPayloads(Map<String, AdapterPayload> payloads) {
            this.adapterPayloads.clear();
            if (payloads != null) {
                payloads.forEach((k, v) -> this.adapterPayloads.put(k, v.copy()));
            }
            return this;
        }

        public Builder putAdapterPayload(String adapterId, AdapterPayload payload) {
            this.adapterPayloads.put(adapterId, payload.copy());
            return this;
        }

        public Builder unknownFields(Map<String, JsonElement> unknownFields) {
            this.unknownFields.clear();
            if (unknownFields != null) {
                unknownFields.forEach((k, v) -> this.unknownFields.put(k, v == null ? null : v.deepCopy()));
            }
            return this;
        }

        public Profile build() {
            return new Profile(this);
        }
    }
}
