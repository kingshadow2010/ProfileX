package com.profilex.core.storage;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.profilex.core.util.AtomicFileWriter;
import com.profilex.core.util.SafePathResolver;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

/**
 * Loads and saves {@link ModSettings} atomically.
 */
public final class ModSettingsStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().serializeNulls().create();
    private final Path settingsFile;

    public ModSettingsStore(SafePathResolver paths) {
        this.settingsFile = paths.settingsFile();
    }

    public ModSettings load() throws IOException {
        AtomicFileWriter.recoverIfNeeded(settingsFile);
        if (!Files.exists(settingsFile)) {
            return new ModSettings();
        }
        String raw = Files.readString(settingsFile, StandardCharsets.UTF_8);
        if (raw.isBlank()) {
            return new ModSettings();
        }
        ModSettings settings = new ModSettings();
        try {
            JsonObject obj = JsonParser.parseString(raw).getAsJsonObject();
            if (obj.has("lastAppliedProfileId") && !obj.get("lastAppliedProfileId").isJsonNull()) {
                settings.setLastAppliedProfileId(UUID.fromString(obj.get("lastAppliedProfileId").getAsString()));
            }
            if (obj.has("lastAppliedAt") && !obj.get("lastAppliedAt").isJsonNull()) {
                settings.setLastAppliedAt(Instant.parse(obj.get("lastAppliedAt").getAsString()));
            }
            if (obj.has("lastAppliedStatus") && !obj.get("lastAppliedStatus").isJsonNull()) {
                settings.setLastAppliedStatus(obj.get("lastAppliedStatus").getAsString());
            }
            if (obj.has("lastBackupId") && !obj.get("lastBackupId").isJsonNull()) {
                settings.setLastBackupId(obj.get("lastBackupId").getAsString());
            }
            if (obj.has("autoBackupBeforeApply")) {
                settings.setAutoBackupBeforeApply(obj.get("autoBackupBeforeApply").getAsBoolean());
            }
            if (obj.has("maxBackups")) {
                settings.setMaxBackups(obj.get("maxBackups").getAsInt());
            }
            if (obj.has("createTemplatesOnFirstRun")) {
                settings.setCreateTemplatesOnFirstRun(obj.get("createTemplatesOnFirstRun").getAsBoolean());
            }
            if (obj.has("recentProfileIds") && obj.get("recentProfileIds").isJsonArray()) {
                JsonArray arr = obj.getAsJsonArray("recentProfileIds");
                for (int i = arr.size() - 1; i >= 0; i--) {
                    JsonElement el = arr.get(i);
                    if (el.isJsonPrimitive()) {
                        settings.recordRecentProfile(UUID.fromString(el.getAsString()));
                    }
                }
            }
        } catch (Exception e) {
            throw new IOException("Corrupted mod settings file at " + settingsFile + ": " + e.getMessage(), e);
        }
        return settings;
    }

    public void save(ModSettings settings) throws IOException {
        JsonObject obj = new JsonObject();
        obj.addProperty("schemaVersion", 1);
        if (settings.lastAppliedProfileId() != null) {
            obj.addProperty("lastAppliedProfileId", settings.lastAppliedProfileId().toString());
        } else {
            obj.add("lastAppliedProfileId", com.google.gson.JsonNull.INSTANCE);
        }
        if (settings.lastAppliedAt() != null) {
            obj.addProperty("lastAppliedAt", settings.lastAppliedAt().toString());
        } else {
            obj.add("lastAppliedAt", com.google.gson.JsonNull.INSTANCE);
        }
        obj.addProperty("lastAppliedStatus", settings.lastAppliedStatus());
        if (settings.lastBackupId() != null) {
            obj.addProperty("lastBackupId", settings.lastBackupId());
        } else {
            obj.add("lastBackupId", com.google.gson.JsonNull.INSTANCE);
        }
        obj.addProperty("autoBackupBeforeApply", settings.autoBackupBeforeApply());
        obj.addProperty("maxBackups", settings.maxBackups());
        obj.addProperty("createTemplatesOnFirstRun", settings.createTemplatesOnFirstRun());
        JsonArray recent = new JsonArray();
        settings.recentProfileIds().forEach(id -> recent.add(id.toString()));
        obj.add("recentProfileIds", recent);

        AtomicFileWriter.writeUtf8(settingsFile, GSON.toJson(obj));
    }
}
