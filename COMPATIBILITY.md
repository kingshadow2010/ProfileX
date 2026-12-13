# Compatibility Matrix

## Supported Minecraft Targets
| Target | Fabric Loader | Fabric API | Mod Menu (Optional) | Java |
| :--- | :--- | :--- | :--- | :--- |
| **Minecraft 1.21** | `>=0.16.0` (built with `0.18.4`) | `0.102.0+1.21` | `11.0.5` | Java 21+ |
| **Minecraft 1.21.11** | `>=0.18.1` (built with `0.18.4`) | `0.141.6+1.21.11` | `17.0.1` | Java 21+ |

## Cross-Version Profile Compatibility (1.21 ↔ 1.21.11)
Profiles saved on Minecraft 1.21 can be imported and previewed on Minecraft 1.21.11 (and vice versa):
- **Shared Vanilla Options:** Video, Gameplay, Audio, Accessibility, Resource Packs, and common KeyBindings use identical canonical IDs across both targets.
- **Differences Handled Safely:**
  - `video.graphics_mode` maps to `GameOptions.getGraphicsMode()` on 1.21 (`FAST`, `FANCY`, `FABULOUS`) and `GameOptions.getPreset()` on 1.21.11 (`FAST`, `FANCY`, `FABULOUS`, `CUSTOM`). Applying `CUSTOM` on 1.21 reports as invalid/unsupported cleanly without crashing.
  - 1.21.11-exclusive options (such as `video.cutout_leaves`, `video.vignette`, `video.improved_transparency`, `video.cloud_render_distance`, `video.weather_radius`, `video.inactivity_fps_limit`, `video.texture_filtering`, `video.max_anisotropy`, `audio.ui`, `gameplay.attack_toggled`, `gameplay.use_toggled`, `accessibility.high_contrast_block_outline`) are skipped with clear reporting when a 1.21.11 profile is applied on 1.21.
  - KeyBindings that exist on 1.21.11 (such as `quickActionsKey`, `toggleGuiKey`, debug keys) or on optional mods not currently installed are reported as `MISSING` in preview and preserved when retaining unsupported fields.

## Third-Party Integrations
- **Mod Menu** (`modmenu`): Verified optional config-screen integration (`ModMenuApi`). ProfileX runs identically when Mod Menu is absent.
- **Iris Shaders** (`iris`, optional): Verified `iris_api_v0` adapter reads/sets shader enabled state via `IrisApi.getInstance().getConfig().areShadersEnabled()` and `setShadersEnabledAndApply(boolean)` when Iris is loaded. Direct shader-pack file switching and shader option editing are **not** exposed by IrisApi v0 and are therefore marked unsupported.
- **Other Mods (e.g., Sodium, custom config mods):** Not scraped from `.minecraft/config`. Only settings exposed through Minecraft's `GameOptions.allKeys` (modded keybindings) or registered `ThirdPartyAdapter` implementations are captured and restored.
