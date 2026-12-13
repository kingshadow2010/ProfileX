package com.profilex.core.storage;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSyntaxException;
import com.profilex.core.profile.AdapterPayload;
import com.profilex.core.profile.Profile;
import com.profilex.core.profile.ResourcePackEntry;
import com.profilex.core.profile.SettingCategory;
import com.profilex.core.profile.SettingType;
import com.profilex.core.profile.SettingValue;
import com.profilex.core.profile.ShaderProfileData;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Safe, schema-aware JSON serializer/deserializer for {@link Profile}.
 * Does not deserialize arbitrary Java types, validates fields strictly,
 * and preserves unknown fields for forward compatibility.
 */
public final class ProfileSerializer {
    public static final int MAX_PROFILE_JSON_BYTES = 2 * 1024 * 1024; // 2 MiB
    private static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().serializeNulls().create();

    private static final Set<String> KNOWN_TOP_LEVEL_KEYS = Set.of(
            "id", "name", "description", "notes", "category", "tags", "favorite",
            "schemaVersion", "createdAt", "updatedAt", "lastAppliedAt",
            "minecraftVersion", "modLoader", "profilexVersion",
            "includedCategories", "settings", "resourcePacks", "shaderData", "adapterPayloads"
    );

    private static final Set<String> KNOWN_SHADER_KEYS = Set.of("enabled", "packName", "options");

    private ProfileSerializer() {}

    public record DeserializedProfile(Profile profile, List<String> migrationNotes) {}

    public static String serialize(Profile profile) {
        return PRETTY_GSON.toJson(toJsonObject(profile));
    }

    public static JsonObject toJsonObject(Profile profile) {
        JsonObject root = new JsonObject();
        // Preserve unknown top-level fields first so known fields win cleanly
        profile.unknownFields().forEach((k, v) -> {
            if (!KNOWN_TOP_LEVEL_KEYS.contains(k) && v != null) {
                root.add(k, v.deepCopy());
            }
        });

        root.addProperty("schemaVersion", profile.schemaVersion());
        root.addProperty("id", profile.id().toString());
        root.addProperty("name", profile.name());
        root.addProperty("description", profile.description());
        root.addProperty("notes", profile.notes());
        root.addProperty("category", profile.category());

        JsonArray tagsArr = new JsonArray();
        profile.tags().forEach(tagsArr::add);
        root.add("tags", tagsArr);

        root.addProperty("favorite", profile.favorite());
        root.addProperty("createdAt", profile.createdAt().toString());
        root.addProperty("updatedAt", profile.updatedAt().toString());
        if (profile.lastAppliedAt() != null) {
            root.addProperty("lastAppliedAt", profile.lastAppliedAt().toString());
        } else {
            root.add("lastAppliedAt", com.google.gson.JsonNull.INSTANCE);
        }
        root.addProperty("minecraftVersion", profile.minecraftVersion());
        root.addProperty("modLoader", profile.modLoader());
        root.addProperty("profilexVersion", profile.profilexVersion());

        JsonArray categoriesArr = new JsonArray();
        profile.includedCategories().forEach(c -> categoriesArr.add(c.id()));
        root.add("includedCategories", categoriesArr);

        JsonObject settingsObj = new JsonObject();
        profile.settings().forEach((id, val) -> settingsObj.add(id, serializeSettingValue(val)));
        root.add("settings", settingsObj);

        JsonArray packsArr = new JsonArray();
        for (ResourcePackEntry entry : profile.resourcePacks()) {
            JsonObject packObj = new JsonObject();
            packObj.addProperty("id", entry.id());
            packObj.addProperty("displayName", entry.displayName());
            packObj.addProperty("enabled", entry.enabled());
            packObj.addProperty("orderIndex", entry.orderIndex());
            packObj.addProperty("required", entry.required());
            packsArr.add(packObj);
        }
        root.add("resourcePacks", packsArr);

        if (profile.shaderData() != null) {
            ShaderProfileData shader = profile.shaderData();
            JsonObject shaderObj = new JsonObject();
            shader.unknownFields().forEach((k, v) -> {
                if (!KNOWN_SHADER_KEYS.contains(k) && v != null) {
                    shaderObj.add(k, v.deepCopy());
                }
            });
            shaderObj.addProperty("enabled", shader.enabled());
            shaderObj.addProperty("packName", shader.packName());
            JsonObject opts = new JsonObject();
            shader.options().forEach(opts::addProperty);
            shaderObj.add("options", opts);
            root.add("shaderData", shaderObj);
        } else {
            root.add("shaderData", com.google.gson.JsonNull.INSTANCE);
        }

        JsonObject adaptersObj = new JsonObject();
        profile.adapterPayloads().forEach((adapterId, payload) -> {
            JsonObject pObj = new JsonObject();
            pObj.addProperty("adapterId", payload.adapterId());
            pObj.addProperty("modId", payload.modId());
            pObj.addProperty("schemaVersion", payload.schemaVersion());
            JsonObject pSettings = new JsonObject();
            payload.settings().forEach((k, v) -> pSettings.add(k, serializeSettingValue(v)));
            pObj.add("settings", pSettings);
            JsonObject extraObj = new JsonObject();
            payload.extraData().forEach((k, v) -> extraObj.add(k, v == null ? com.google.gson.JsonNull.INSTANCE : v.deepCopy()));
            pObj.add("extraData", extraObj);
            adaptersObj.add(adapterId, pObj);
        });
        root.add("adapterPayloads", adaptersObj);

        return root;
    }

    public static DeserializedProfile deserialize(String json) throws ProfileValidationException {
        if (json == null || json.isBlank()) {
            throw new ProfileValidationException("Profile JSON is empty");
        }
        byte[] utf8 = json.getBytes(StandardCharsets.UTF_8);
        if (utf8.length > MAX_PROFILE_JSON_BYTES) {
            throw new ProfileValidationException("Profile JSON exceeds maximum allowed size (" + MAX_PROFILE_JSON_BYTES + " bytes)");
        }

        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(json);
        } catch (JsonSyntaxException e) {
            throw new ProfileValidationException("Malformed profile JSON: " + e.getMessage(), e);
        }
        if (!parsed.isJsonObject()) {
            throw new ProfileValidationException("Profile JSON root must be an object");
        }

        ProfileMigrator.MigrationResult migrated = ProfileMigrator.migrateSchema(parsed.getAsJsonObject());
        JsonObject root = migrated.migratedJson();

        UUID id = parseUuid(root, "id");
        String name = requireNonBlankString(root, "name", "Untitled Profile");
        String description = optionalString(root, "description", "");
        String notes = optionalString(root, "notes", "");
        String category = optionalString(root, "category", "Custom");
        boolean favorite = optionalBoolean(root, "favorite", false);
        int schemaVersion = optionalInt(root, "schemaVersion", Profile.CURRENT_SCHEMA_VERSION);
        Instant createdAt = optionalInstant(root, "createdAt", Instant.now());
        Instant updatedAt = optionalInstant(root, "updatedAt", createdAt);
        Instant lastAppliedAt = nullableInstant(root, "lastAppliedAt");
        String minecraftVersion = optionalString(root, "minecraftVersion", "unknown");
        String modLoader = optionalString(root, "modLoader", "fabric");
        String profilexVersion = optionalString(root, "profilexVersion", "1.0.0");

        List<String> tags = parseStringList(root.get("tags"), "tags");

        EnumSet<SettingCategory> categories = EnumSet.noneOf(SettingCategory.class);
        if (root.has("includedCategories") && !root.get("includedCategories").isJsonNull()) {
            JsonElement catEl = root.get("includedCategories");
            if (!catEl.isJsonArray()) {
                throw new ProfileValidationException("'includedCategories' must be a JSON array");
            }
            for (JsonElement item : catEl.getAsJsonArray()) {
                if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) {
                    throw new ProfileValidationException("Category entry must be a string");
                }
                SettingCategory.fromId(item.getAsString()).ifPresent(categories::add);
            }
        }

        Map<String, SettingValue> settings = new LinkedHashMap<>();
        if (root.has("settings") && !root.get("settings").isJsonNull()) {
            JsonElement sEl = root.get("settings");
            if (!sEl.isJsonObject()) {
                throw new ProfileValidationException("'settings' must be a JSON object");
            }
            for (Map.Entry<String, JsonElement> entry : sEl.getAsJsonObject().entrySet()) {
                String settingId = entry.getKey();
                if (settingId.isBlank() || settingId.length() > 160) {
                    throw new ProfileValidationException("Invalid setting ID: '" + settingId + "'");
                }
                settings.put(settingId, deserializeSettingValue(settingId, entry.getValue()));
            }
        }

        List<ResourcePackEntry> resourcePacks = new ArrayList<>();
        if (root.has("resourcePacks") && !root.get("resourcePacks").isJsonNull()) {
            JsonElement rpEl = root.get("resourcePacks");
            if (!rpEl.isJsonArray()) {
                throw new ProfileValidationException("'resourcePacks' must be a JSON array");
            }
            int idx = 0;
            for (JsonElement item : rpEl.getAsJsonArray()) {
                if (!item.isJsonObject()) {
                    throw new ProfileValidationException("Resource pack entry must be an object");
                }
                JsonObject obj = item.getAsJsonObject();
                String rpId = requireNonBlankString(obj, "id", null);
                String rpName = optionalString(obj, "displayName", rpId);
                boolean enabled = optionalBoolean(obj, "enabled", true);
                int orderIndex = optionalInt(obj, "orderIndex", idx);
                boolean required = optionalBoolean(obj, "required", false);
                resourcePacks.add(new ResourcePackEntry(rpId, rpName, enabled, orderIndex, required));
                idx++;
            }
        }

        ShaderProfileData shaderData = null;
        if (root.has("shaderData") && !root.get("shaderData").isJsonNull()) {
            JsonElement shEl = root.get("shaderData");
            if (!shEl.isJsonObject()) {
                throw new ProfileValidationException("'shaderData' must be a JSON object");
            }
            JsonObject shObj = shEl.getAsJsonObject();
            boolean enabled = optionalBoolean(shObj, "enabled", false);
            String packName = optionalString(shObj, "packName", "");
            Map<String, String> shaderOpts = new LinkedHashMap<>();
            if (shObj.has("options") && !shObj.get("options").isJsonNull()) {
                if (!shObj.get("options").isJsonObject()) {
                    throw new ProfileValidationException("'shaderData.options' must be a JSON object");
                }
                for (Map.Entry<String, JsonElement> opt : shObj.getAsJsonObject("options").entrySet()) {
                    if (opt.getValue().isJsonPrimitive()) {
                        shaderOpts.put(opt.getKey(), opt.getValue().getAsString());
                    }
                }
            }
            Map<String, JsonElement> shUnknown = new LinkedHashMap<>();
            shObj.entrySet().forEach(e -> {
                if (!KNOWN_SHADER_KEYS.contains(e.getKey())) {
                    shUnknown.put(e.getKey(), e.getValue().deepCopy());
                }
            });
            shaderData = new ShaderProfileData(enabled, packName, shaderOpts, shUnknown);
        }

        Map<String, AdapterPayload> adapterPayloads = new LinkedHashMap<>();
        if (root.has("adapterPayloads") && !root.get("adapterPayloads").isJsonNull()) {
            JsonElement adEl = root.get("adapterPayloads");
            if (!adEl.isJsonObject()) {
                throw new ProfileValidationException("'adapterPayloads' must be a JSON object");
            }
            for (Map.Entry<String, JsonElement> entry : adEl.getAsJsonObject().entrySet()) {
                if (!entry.getValue().isJsonObject()) {
                    throw new ProfileValidationException("Adapter payload must be an object: " + entry.getKey());
                }
                JsonObject pObj = entry.getValue().getAsJsonObject();
                String adapterId = optionalString(pObj, "adapterId", entry.getKey());
                String modId = optionalString(pObj, "modId", adapterId);
                int aSchema = optionalInt(pObj, "schemaVersion", 1);
                Map<String, SettingValue> aSettings = new LinkedHashMap<>();
                if (pObj.has("settings") && pObj.get("settings").isJsonObject()) {
                    for (Map.Entry<String, JsonElement> sEntry : pObj.getAsJsonObject("settings").entrySet()) {
                        aSettings.put(sEntry.getKey(), deserializeSettingValue(sEntry.getKey(), sEntry.getValue()));
                    }
                }
                Map<String, JsonElement> extraData = new LinkedHashMap<>();
                if (pObj.has("extraData") && pObj.get("extraData").isJsonObject()) {
                    pObj.getAsJsonObject("extraData").entrySet().forEach(e ->
                            extraData.put(e.getKey(), e.getValue().deepCopy()));
                }
                adapterPayloads.put(adapterId, new AdapterPayload(adapterId, modId, aSchema, aSettings, extraData));
            }
        }

        Map<String, JsonElement> unknownFields = new LinkedHashMap<>();
        root.entrySet().forEach(e -> {
            if (!KNOWN_TOP_LEVEL_KEYS.contains(e.getKey())) {
                unknownFields.put(e.getKey(), e.getValue().deepCopy());
            }
        });

        Profile profile = Profile.builder()
                .id(id)
                .name(name)
                .description(description)
                .notes(notes)
                .category(category)
                .tags(tags)
                .favorite(favorite)
                .schemaVersion(schemaVersion)
                .createdAt(createdAt)
                .updatedAt(updatedAt)
                .lastAppliedAt(lastAppliedAt)
                .minecraftVersion(minecraftVersion)
                .modLoader(modLoader)
                .profilexVersion(profilexVersion)
                .includedCategories(categories)
                .settings(settings)
                .resourcePacks(resourcePacks)
                .shaderData(shaderData)
                .adapterPayloads(adapterPayloads)
                .unknownFields(unknownFields)
                .build();

        return new DeserializedProfile(profile, migrated.notes());
    }

    public static JsonElement serializeSettingValue(SettingValue value) {
        JsonObject obj = new JsonObject();
        obj.addProperty("type", value.type().name());
        switch (value.type()) {
            case BOOLEAN -> obj.addProperty("value", value.asBoolean());
            case INTEGER -> obj.addProperty("value", value.asInt());
            case DOUBLE -> obj.addProperty("value", value.asDouble());
            case STRING, ENUM -> obj.addProperty("value", value.asString());
            case KEYBIND -> {
                SettingValue.KeybindData kb = value.asKeybind();
                JsonObject kbObj = new JsonObject();
                kbObj.addProperty("inputType", kb.inputType());
                kbObj.addProperty("code", kb.code());
                kbObj.addProperty("boundKeyName", kb.boundKeyName());
                JsonArray mods = new JsonArray();
                kb.modifiers().forEach(mods::add);
                kbObj.add("modifiers", mods);
                obj.add("value", kbObj);
            }
            case STRING_LIST -> {
                JsonArray arr = new JsonArray();
                value.asStringList().forEach(arr::add);
                obj.add("value", arr);
            }
            case UNKNOWN -> {
                if (value.rawJson() != null) {
                    return value.rawJson();
                }
                obj.add("value", com.google.gson.JsonNull.INSTANCE);
            }
        }
        return obj;
    }

    public static SettingValue deserializeSettingValue(String settingId, JsonElement element) throws ProfileValidationException {
        if (element == null || element.isJsonNull()) {
            throw new ProfileValidationException("Setting '" + settingId + "' cannot be null");
        }
        if (!element.isJsonObject()) {
            // Support simplified primitive values in v0/manual JSON gracefully
            if (element.isJsonPrimitive()) {
                JsonPrimitive prim = element.getAsJsonPrimitive();
                if (prim.isBoolean()) return SettingValue.ofBoolean(prim.getAsBoolean());
                if (prim.isNumber()) {
                    double d = prim.getAsDouble();
                    if (!Double.isFinite(d)) {
                        throw new ProfileValidationException("Non-finite number in setting '" + settingId + "'");
                    }
                    if (Math.floor(d) == d && d >= Integer.MIN_VALUE && d <= Integer.MAX_VALUE && !prim.getAsString().contains(".")) {
                        return SettingValue.ofInt(prim.getAsInt());
                    }
                    return SettingValue.ofDouble(d);
                }
                if (prim.isString()) return SettingValue.ofString(prim.getAsString());
            }
            return SettingValue.ofUnknown(element);
        }

        JsonObject obj = element.getAsJsonObject();
        if (!obj.has("type") || !obj.get("type").isJsonPrimitive()) {
            return SettingValue.ofUnknown(element);
        }
        String rawType = obj.get("type").getAsString();
        SettingType type;
        try {
            type = SettingType.valueOf(rawType.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return SettingValue.ofUnknown(element);
        }

        JsonElement valEl = obj.get("value");
        if (valEl == null || valEl.isJsonNull()) {
            if (type == SettingType.UNKNOWN) {
                return SettingValue.ofUnknown(element);
            }
            throw new ProfileValidationException("Missing 'value' for setting '" + settingId + "'");
        }

        return switch (type) {
            case BOOLEAN -> {
                if (!valEl.isJsonPrimitive() || !valEl.getAsJsonPrimitive().isBoolean()) {
                    throw new ProfileValidationException("Expected boolean for setting '" + settingId + "'");
                }
                yield SettingValue.ofBoolean(valEl.getAsBoolean());
            }
            case INTEGER -> {
                if (!valEl.isJsonPrimitive() || !valEl.getAsJsonPrimitive().isNumber()) {
                    throw new ProfileValidationException("Expected integer for setting '" + settingId + "'");
                }
                double d = valEl.getAsDouble();
                if (!Double.isFinite(d) || Math.floor(d) != d || d < Integer.MIN_VALUE || d > Integer.MAX_VALUE) {
                    throw new ProfileValidationException("Invalid integer for setting '" + settingId + "': " + d);
                }
                yield SettingValue.ofInt(valEl.getAsInt());
            }
            case DOUBLE -> {
                if (!valEl.isJsonPrimitive() || !valEl.getAsJsonPrimitive().isNumber()) {
                    throw new ProfileValidationException("Expected double for setting '" + settingId + "'");
                }
                double d = valEl.getAsDouble();
                if (!Double.isFinite(d)) {
                    throw new ProfileValidationException("Non-finite double for setting '" + settingId + "'");
                }
                yield SettingValue.ofDouble(d);
            }
            case STRING -> {
                if (!valEl.isJsonPrimitive() || !valEl.getAsJsonPrimitive().isString()) {
                    throw new ProfileValidationException("Expected string for setting '" + settingId + "'");
                }
                yield SettingValue.ofString(valEl.getAsString());
            }
            case ENUM -> {
                if (!valEl.isJsonPrimitive() || !valEl.getAsJsonPrimitive().isString()) {
                    throw new ProfileValidationException("Expected enum string for setting '" + settingId + "'");
                }
                yield SettingValue.ofEnum(valEl.getAsString());
            }
            case KEYBIND -> {
                if (!valEl.isJsonObject()) {
                    throw new ProfileValidationException("Expected keybind object for setting '" + settingId + "'");
                }
                JsonObject kb = valEl.getAsJsonObject();
                String inputType = optionalString(kb, "inputType", "key.keyboard");
                if (!inputType.equals("key.keyboard") && !inputType.equals("key.mouse") && !inputType.equals("key.scancode")) {
                    throw new ProfileValidationException("Unsupported keybind inputType '" + inputType + "' for '" + settingId + "'");
                }
                int code = optionalInt(kb, "code", -1);
                if (code < -1 || code > 10000) {
                    throw new ProfileValidationException("Invalid keybind code " + code + " for '" + settingId + "'");
                }
                String boundKeyName = optionalString(kb, "boundKeyName", "");
                List<String> mods = parseStringList(kb.get("modifiers"), settingId + ".modifiers");
                yield SettingValue.ofKeybind(new SettingValue.KeybindData(inputType, code, boundKeyName, mods));
            }
            case STRING_LIST -> SettingValue.ofStringList(parseStringList(valEl, settingId));
            case UNKNOWN -> SettingValue.ofUnknown(element);
        };
    }

    private static UUID parseUuid(JsonObject obj, String field) throws ProfileValidationException {
        if (!obj.has(field) || obj.get(field).isJsonNull()) {
            throw new ProfileValidationException("Missing required UUID field '" + field + "'");
        }
        JsonElement el = obj.get(field);
        if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
            throw new ProfileValidationException("Field '" + field + "' must be a UUID string");
        }
        try {
            return UUID.fromString(el.getAsString().trim());
        } catch (IllegalArgumentException e) {
            throw new ProfileValidationException("Invalid UUID in '" + field + "': " + el.getAsString(), e);
        }
    }

    private static String requireNonBlankString(JsonObject obj, String field, String fallbackIfMissing) throws ProfileValidationException {
        if (!obj.has(field) || obj.get(field).isJsonNull()) {
            if (fallbackIfMissing != null) return fallbackIfMissing;
            throw new ProfileValidationException("Missing required field '" + field + "'");
        }
        JsonElement el = obj.get(field);
        if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
            throw new ProfileValidationException("Field '" + field + "' must be a string");
        }
        String val = el.getAsString();
        if (val.isBlank()) {
            if (fallbackIfMissing != null) return fallbackIfMissing;
            throw new ProfileValidationException("Field '" + field + "' must not be blank");
        }
        return val;
    }

    private static String optionalString(JsonObject obj, String field, String defaultVal) throws ProfileValidationException {
        if (!obj.has(field) || obj.get(field).isJsonNull()) {
            return defaultVal;
        }
        JsonElement el = obj.get(field);
        if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
            throw new ProfileValidationException("Field '" + field + "' must be a string");
        }
        return el.getAsString();
    }

    private static boolean optionalBoolean(JsonObject obj, String field, boolean defaultVal) throws ProfileValidationException {
        if (!obj.has(field) || obj.get(field).isJsonNull()) {
            return defaultVal;
        }
        JsonElement el = obj.get(field);
        if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isBoolean()) {
            throw new ProfileValidationException("Field '" + field + "' must be a boolean");
        }
        return el.getAsBoolean();
    }

    private static int optionalInt(JsonObject obj, String field, int defaultVal) throws ProfileValidationException {
        if (!obj.has(field) || obj.get(field).isJsonNull()) {
            return defaultVal;
        }
        JsonElement el = obj.get(field);
        if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) {
            throw new ProfileValidationException("Field '" + field + "' must be an integer");
        }
        return el.getAsInt();
    }

    private static Instant optionalInstant(JsonObject obj, String field, Instant defaultVal) throws ProfileValidationException {
        if (!obj.has(field) || obj.get(field).isJsonNull()) {
            return defaultVal;
        }
        return parseInstant(obj.get(field), field);
    }

    private static Instant nullableInstant(JsonObject obj, String field) throws ProfileValidationException {
        if (!obj.has(field) || obj.get(field).isJsonNull()) {
            return null;
        }
        return parseInstant(obj.get(field), field);
    }

    private static Instant parseInstant(JsonElement el, String field) throws ProfileValidationException {
        if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
            throw new ProfileValidationException("Timestamp field '" + field + "' must be an ISO-8601 string");
        }
        try {
            return Instant.parse(el.getAsString().trim());
        } catch (DateTimeParseException e) {
            throw new ProfileValidationException("Invalid ISO-8601 timestamp in '" + field + "': " + el.getAsString(), e);
        }
    }

    private static List<String> parseStringList(JsonElement el, String field) throws ProfileValidationException {
        if (el == null || el.isJsonNull()) {
            return List.of();
        }
        if (!el.isJsonArray()) {
            throw new ProfileValidationException("Field '" + field + "' must be a JSON array");
        }
        List<String> out = new ArrayList<>();
        for (JsonElement item : el.getAsJsonArray()) {
            if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) {
                throw new ProfileValidationException("Array '" + field + "' must contain only strings");
            }
            out.add(item.getAsString());
        }
        return out;
    }
}
