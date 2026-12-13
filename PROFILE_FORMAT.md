# ProfileX Profile Format Specification (`schemaVersion: 1`)

ProfileX stores each profile in `.minecraft/config/profilex/profiles/<uuid>.json` as UTF-8 JSON.

## Top-Level Fields

| Field | Type | Description |
| :--- | :--- | :--- |
| `schemaVersion` | integer | Format schema version (currently `1`). |
| `id` | UUID string | Stable unique profile identifier. |
| `name` | string | Human-readable profile name (duplicates allowed). |
| `description` | string | Short summary of the profile. |
| `notes` | string | Free-form user notes. |
| `category` | string | Organizational category (e.g., `PvP`, `FPS`, `Custom`). |
| `tags` | string[] | Searchable tags. |
| `favorite` | boolean | Favorite flag. |
| `createdAt` | ISO-8601 string | UTC creation timestamp. |
| `updatedAt` | ISO-8601 string | UTC last modification timestamp. |
| `lastAppliedAt` | ISO-8601 string \| null | UTC timestamp when last applied successfully. |
| `minecraftVersion` | string | Target Minecraft version when captured (e.g., `"1.21"`, `"1.21.11"`). |
| `modLoader` | string | Loader metadata (e.g., `"fabric-loader:0.18.4"`). |
| `profilexVersion` | string | ProfileX version that saved the file. |
| `includedCategories` | string[] | Categories managed by this profile (`controls`, `video`, `gameplay`, `audio`, `accessibility`, `resource_packs`, `shaders`, `third_party`). |
| `settings` | object | Map of canonical setting IDs to typed `SettingValue` objects. |
| `resourcePacks` | array | Ordered list of resource pack entries (`id`, `displayName`, `enabled`, `orderIndex`, `required`). |
| `shaderData` | object \| null | Optional shader configuration snapshot. |
| `adapterPayloads` | object | Map of `adapterId` -> versioned `AdapterPayload`. |

## `SettingValue` Format

Each entry under `settings` has `"type"` and `"value"`:

```json
{
  "video.render_distance": { "type": "INTEGER", "value": 12 },
  "video.vsync": { "type": "BOOLEAN", "value": false },
  "video.gamma": { "type": "DOUBLE", "value": 0.5 },
  "video.graphics_mode": { "type": "ENUM", "value": "FANCY" },
  "audio.sound_device": { "type": "STRING", "value": "" },
  "keybind.key.forward": {
    "type": "KEYBIND",
    "value": {
      "inputType": "key.keyboard",
      "code": 87,
      "boundKeyName": "key.keyboard.w",
      "modifiers": []
    }
  }
}
```

## Example Profile

```json
{
  "schemaVersion": 1,
  "id": "9f1c2e34-5a6b-4c7d-8e9f-0123456789ab",
  "name": "PvP Clarity",
  "description": "High framerate and crisp visibility",
  "notes": "Used for duels and minigames",
  "category": "PvP",
  "tags": ["pvp", "fps"],
  "favorite": true,
  "createdAt": "2026-12-04T12:00:00Z",
  "updatedAt": "2026-12-04T12:00:00Z",
  "lastAppliedAt": null,
  "minecraftVersion": "1.21.11",
  "modLoader": "fabric-loader:0.18.4",
  "profilexVersion": "1.0.0",
  "includedCategories": ["controls", "video", "gameplay", "audio", "resource_packs"],
  "settings": {
    "video.render_distance": { "type": "INTEGER", "value": 10 },
    "video.vsync": { "type": "BOOLEAN", "value": false }
  },
  "resourcePacks": [
    { "id": "vanilla", "displayName": "Default", "enabled": true, "orderIndex": 0, "required": true }
  ],
  "shaderData": null,
  "adapterPayloads": {}
}
```

## Forward Compatibility & Migrations
- Unknown top-level fields, unknown `SettingValue` types, and unavailable `adapterPayloads` are preserved on load/save.
- Legacy `schemaVersion: 0` (or missing `schemaVersion`) files are automatically migrated to `v1`, and known setting ID aliases (e.g., `video.entity_distance` -> `video.entity_distance_scaling`) are normalized explicitly.
- Exported `.profilex.zip` archives contain only `manifest.json` (with SHA-256 digest of `profile.json`) and `profile.json`. Any other archive entries or path-traversal attempts are rejected.
