package com.profilex.core;

import com.google.gson.JsonParser;
import com.profilex.core.profile.AdapterPayload;
import com.profilex.core.profile.Profile;
import com.profilex.core.profile.ResourcePackEntry;
import com.profilex.core.profile.SettingCategory;
import com.profilex.core.profile.SettingValue;
import com.profilex.core.storage.ProfileRepository;
import com.profilex.core.storage.ProfileSerializer;
import com.profilex.core.storage.ProfileValidationException;
import com.profilex.core.util.SafePathResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ProfileSerializationTest {

    @Test
    void createsUniqueIdsAndSupportsDuplicateNames(@TempDir Path tempDir) throws Exception {
        ProfileRepository repo = new ProfileRepository(new SafePathResolver(tempDir));
        Profile p1 = Profile.builder().name("PvP").includeCategory(SettingCategory.VIDEO).build();
        Profile p2 = Profile.builder().name("PvP").includeCategory(SettingCategory.AUDIO).build();

        assertNotEquals(p1.id(), p2.id());
        repo.save(p1);
        repo.save(p2);

        ProfileRepository reloaded = new ProfileRepository(new SafePathResolver(tempDir));
        reloaded.loadAll();
        assertEquals(2, reloaded.listAll().size());
        assertEquals(2, reloaded.findByName("PvP").size());
    }

    @Test
    void renameDuplicateFavoriteAndDelete(@TempDir Path tempDir) throws Exception {
        ProfileRepository repo = new ProfileRepository(new SafePathResolver(tempDir));
        Profile original = Profile.builder()
                .name("Survival")
                .description("Vanilla survival")
                .tags(List.of("survival", "chill"))
                .includeCategory(SettingCategory.VIDEO)
                .putSetting("video.render_distance", SettingValue.ofInt(12))
                .build();
        repo.save(original);

        Profile renamed = repo.rename(original.id(), "Hardcore Survival");
        assertEquals("Hardcore Survival", renamed.name());

        Profile fav = repo.toggleFavorite(original.id());
        assertTrue(fav.favorite());

        Profile copy = repo.duplicate(original.id(), "Hardcore Copy");
        assertNotEquals(original.id(), copy.id());
        assertEquals(SettingValue.ofInt(12), copy.settings().get("video.render_distance"));

        assertTrue(repo.delete(original.id()));
        assertTrue(repo.findById(original.id()).isEmpty());
        assertTrue(repo.findById(copy.id()).isPresent());
    }

    @Test
    void preservesUnknownFieldsAndAdapterPayloadsOnRoundTrip() throws Exception {
        String rawJson = """
                {
                  "schemaVersion": 99,
                  "id": "11111111-2222-3333-4444-555555555555",
                  "name": "Future Profile",
                  "includedCategories": ["video", "third_party"],
                  "futureTopLevelFlag": {"nested": [1, 2, 3]},
                  "settings": {
                    "video.render_distance": {"type": "INTEGER", "value": 16},
                    "video.future_raytrace": {"type": "FUTURE_RAY", "value": {"samples": 4}}
                  },
                  "adapterPayloads": {
                    "sodium": {
                      "adapterId": "sodium",
                      "modId": "sodium",
                      "schemaVersion": 2,
                      "settings": {
                        "quality.leaves": {"type": "ENUM", "value": "FANCY"}
                      },
                      "extraData": {"customBlob": "keep-me"}
                    }
                  }
                }
                """;

        ProfileSerializer.DeserializedProfile res = ProfileSerializer.deserialize(rawJson);
        Profile p = res.profile();
        assertEquals(99, p.schemaVersion());
        assertTrue(p.unknownFields().containsKey("futureTopLevelFlag"));
        assertTrue(p.settings().containsKey("video.future_raytrace"));
        assertTrue(p.adapterPayloads().containsKey("sodium"));

        String reserialized = ProfileSerializer.serialize(p);
        var rootObj = JsonParser.parseString(reserialized).getAsJsonObject();
        assertTrue(rootObj.has("futureTopLevelFlag"));
        assertEquals("keep-me", rootObj.getAsJsonObject("adapterPayloads")
                .getAsJsonObject("sodium")
                .getAsJsonObject("extraData")
                .get("customBlob").getAsString());
    }

    @Test
    void migratesLegacyV0SchemaAndAliasedIds() throws Exception {
        String legacyJson = """
                {
                  "id": "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
                  "name": "Legacy Setup",
                  "categories": ["video", "gameplay"],
                  "settings": {
                    "video.entity_distance": 1.25,
                    "gameplay.main_hand": {"type": "ENUM", "value": "RIGHT"}
                  }
                }
                """;

        ProfileSerializer.DeserializedProfile res = ProfileSerializer.deserialize(legacyJson);
        Profile p = res.profile();
        assertEquals(Profile.CURRENT_SCHEMA_VERSION, p.schemaVersion());
        assertTrue(p.includedCategories().contains(SettingCategory.VIDEO));
        assertTrue(p.settings().containsKey("video.entity_distance_scaling"));
        assertTrue(p.settings().containsKey("gameplay.main_arm"));
        assertFalse(res.migrationNotes().isEmpty());
    }

    @Test
    void rejectsMalformedJsonAndInvalidValues() {
        assertThrows(ProfileValidationException.class, () -> ProfileSerializer.deserialize("{not valid json"));
        assertThrows(ProfileValidationException.class, () -> ProfileSerializer.deserialize("[]"));
        assertThrows(ProfileValidationException.class, () -> ProfileSerializer.deserialize("{\"name\":\"Missing UUID\"}"));
        assertThrows(ProfileValidationException.class, () -> ProfileSerializer.deserialize("""
                {
                  "schemaVersion": 1,
                  "id": "not-a-uuid",
                  "name": "Bad"
                }
                """));
        assertThrows(ProfileValidationException.class, () -> ProfileSerializer.deserialize("""
                {
                  "schemaVersion": 1,
                  "id": "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
                  "name": "Bad Number",
                  "settings": {
                    "video.render_distance": {"type": "INTEGER", "value": 12.5}
                  }
                }
                """));
    }

    @Test
    void rejectsOversizedJsonPayload() {
        String huge = "{\"schemaVersion\":1,\"id\":\"aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee\",\"name\":\""
                + "x".repeat(ProfileSerializer.MAX_PROFILE_JSON_BYTES + 100) + "\"}";
        assertThrows(ProfileValidationException.class, () -> ProfileSerializer.deserialize(huge));
    }
}
