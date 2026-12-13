package com.profilex.core.storage;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.profilex.core.profile.Profile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Handles schema migrations for stored profile JSON and explicit cross-version
 * setting ID migration rules.
 */
public final class ProfileMigrator {
    private static final Map<String, String> RENAMED_SETTING_IDS = Map.of(
            // Legacy/alias mappings normalized to canonical ProfileX setting IDs
            "video.entity_distance", "video.entity_distance_scaling",
            "video.max_framerate", "video.max_fps",
            "gameplay.main_hand", "gameplay.main_arm",
            "accessibility.subtitles", "accessibility.show_subtitles"
    );

    private ProfileMigrator() {}

    public record MigrationResult(JsonObject migratedJson, List<String> notes, boolean migrated) {}

    /**
     * Migrates raw profile JSON from older schema versions to {@link Profile#CURRENT_SCHEMA_VERSION}.
     */
    public static MigrationResult migrateSchema(JsonObject root) throws ProfileValidationException {
        if (root == null) {
            throw new ProfileValidationException("Profile root must be a JSON object");
        }
        JsonObject copy = root.deepCopy();
        List<String> notes = new ArrayList<>();
        boolean migrated = false;

        int schemaVersion = 0;
        if (copy.has("schemaVersion")) {
            JsonElement sv = copy.get("schemaVersion");
            if (!sv.isJsonPrimitive() || !sv.getAsJsonPrimitive().isNumber()) {
                throw new ProfileValidationException("Invalid schemaVersion field");
            }
            schemaVersion = sv.getAsInt();
        }

        if (schemaVersion < 0) {
            throw new ProfileValidationException("Negative schemaVersion is not valid: " + schemaVersion);
        }

        if (schemaVersion == 0) {
            // Migrate v0 (early/unversioned layout) -> v1
            if (!copy.has("includedCategories") && copy.has("categories")) {
                copy.add("includedCategories", copy.get("categories"));
                copy.remove("categories");
            }
            if (!copy.has("includedCategories")) {
                JsonArray inferred = new JsonArray();
                if (copy.has("settings") && copy.get("settings").isJsonObject()) {
                    Set<String> prefixes = new java.util.LinkedHashSet<>();
                    for (String key : copy.getAsJsonObject("settings").keySet()) {
                        int dot = key.indexOf('.');
                        if (dot > 0) {
                            prefixes.add(key.substring(0, dot));
                        }
                    }
                    prefixes.forEach(inferred::add);
                }
                if (copy.has("resourcePacks")) {
                    inferred.add("resource_packs");
                }
                copy.add("includedCategories", inferred);
            }
            copy.addProperty("schemaVersion", Profile.CURRENT_SCHEMA_VERSION);
            notes.add("Migrated profile schema v0 -> v1");
            migrated = true;
        } else if (schemaVersion > Profile.CURRENT_SCHEMA_VERSION) {
            // Forward-compatible: keep higher schemaVersion intact and record note
            notes.add("Profile was created with newer schema v" + schemaVersion
                    + " (current v" + Profile.CURRENT_SCHEMA_VERSION + "); unknown fields will be preserved.");
        }

        // Normalize known renamed setting IDs without guessing arbitrary names
        if (copy.has("settings") && copy.get("settings").isJsonObject()) {
            JsonObject settingsObj = copy.getAsJsonObject("settings");
            Map<String, JsonElement> renames = new LinkedHashMap<>();
            List<String> toRemove = new ArrayList<>();
            for (String key : settingsObj.keySet()) {
                String canonical = RENAMED_SETTING_IDS.get(key);
                if (canonical != null && !settingsObj.has(canonical)) {
                    renames.put(canonical, settingsObj.get(key));
                    toRemove.add(key);
                    notes.add("Mapped setting ID '" + key + "' -> '" + canonical + "'");
                    migrated = true;
                }
            }
            toRemove.forEach(settingsObj::remove);
            renames.forEach(settingsObj::add);
        }

        return new MigrationResult(copy, notes, migrated);
    }

    public static String resolveCanonicalSettingId(String settingId) {
        return RENAMED_SETTING_IDS.getOrDefault(settingId, settingId);
    }
}
