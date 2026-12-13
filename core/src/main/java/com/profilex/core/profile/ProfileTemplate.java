package com.profilex.core.profile;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Optional built-in starter templates, clearly labeled as suggested defaults
 * rather than guaranteed optimal configurations.
 */
public record ProfileTemplate(
        String templateId,
        String name,
        String description,
        String category,
        List<String> tags,
        Set<SettingCategory> includedCategories,
        Map<String, SettingValue> suggestedSettings
) {
    public Profile toProfile(String minecraftVersion, String modLoader) {
        return Profile.builder()
                .name(name)
                .description(description + " (Suggested starter template)")
                .category(category)
                .tags(tags)
                .minecraftVersion(minecraftVersion)
                .modLoader(modLoader)
                .includedCategories(includedCategories)
                .settings(suggestedSettings)
                .notes("Created from built-in suggested template: " + templateId)
                .build();
    }

    public static List<ProfileTemplate> builtInTemplates() {
        return List.of(
                new ProfileTemplate(
                        "pvp_clarity",
                        "PvP Clarity (Suggested)",
                        "Clean visuals and responsive camera settings for PvP",
                        "PvP",
                        List.of("pvp", "template", "combat"),
                        Set.of(SettingCategory.VIDEO, SettingCategory.GAMEPLAY, SettingCategory.AUDIO),
                        Map.of(
                                "video.render_distance", SettingValue.ofInt(10),
                                "video.simulation_distance", SettingValue.ofInt(8),
                                "video.max_fps", SettingValue.ofInt(260),
                                "video.vsync", SettingValue.ofBoolean(false),
                                "video.particles", SettingValue.ofEnum("DECREASED"),
                                "video.clouds", SettingValue.ofEnum("OFF"),
                                "gameplay.view_bobbing", SettingValue.ofBoolean(false),
                                "gameplay.auto_jump", SettingValue.ofBoolean(false),
                                "gameplay.attack_indicator", SettingValue.ofEnum("CROSSHAIR")
                        )
                ),
                new ProfileTemplate(
                        "low_end_performance",
                        "Low-End Performance (Suggested)",
                        "Reduced visual load for lower-end hardware",
                        "Performance",
                        List.of("fps", "low-end", "template"),
                        Set.of(SettingCategory.VIDEO, SettingCategory.GAMEPLAY),
                        Map.of(
                                "video.graphics_mode", SettingValue.ofEnum("FAST"),
                                "video.render_distance", SettingValue.ofInt(6),
                                "video.simulation_distance", SettingValue.ofInt(5),
                                "video.max_fps", SettingValue.ofInt(120),
                                "video.vsync", SettingValue.ofBoolean(false),
                                "video.particles", SettingValue.ofEnum("MINIMAL"),
                                "video.clouds", SettingValue.ofEnum("OFF"),
                                "video.biome_blend", SettingValue.ofInt(0),
                                "video.entity_distance_scaling", SettingValue.ofDouble(0.75),
                                "video.mipmap_levels", SettingValue.ofInt(2)
                        )
                ),
                new ProfileTemplate(
                        "building_scenic",
                        "Building & Scenic (Suggested)",
                        "Higher view distance and visual polish for creative building",
                        "Building",
                        List.of("building", "scenic", "template"),
                        Set.of(SettingCategory.VIDEO, SettingCategory.AUDIO),
                        Map.of(
                                "video.graphics_mode", SettingValue.ofEnum("FANCY"),
                                "video.render_distance", SettingValue.ofInt(16),
                                "video.simulation_distance", SettingValue.ofInt(10),
                                "video.clouds", SettingValue.ofEnum("FANCY"),
                                "video.particles", SettingValue.ofEnum("ALL"),
                                "video.biome_blend", SettingValue.ofInt(3)
                        )
                ),
                new ProfileTemplate(
                        "recording_streaming",
                        "Recording & Streaming (Suggested)",
                        "Consistent frame pacing and balanced audio for capture",
                        "Recording",
                        List.of("recording", "streaming", "template"),
                        Set.of(SettingCategory.VIDEO, SettingCategory.AUDIO),
                        Map.of(
                                "video.vsync", SettingValue.ofBoolean(true),
                                "video.max_fps", SettingValue.ofInt(60),
                                "video.fov_effects", SettingValue.ofDouble(0.5),
                                "audio.master", SettingValue.ofDouble(0.8),
                                "audio.music", SettingValue.ofDouble(0.0)
                        )
                )
        );
    }
}
