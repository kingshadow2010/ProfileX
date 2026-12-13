package com.profilex.core.profile;

import java.util.Locale;
import java.util.Optional;

/**
 * Logical categories of configuration managed by ProfileX.
 */
public enum SettingCategory {
    CONTROLS("controls", "Controls & Keybindings", false),
    VIDEO("video", "Video & Graphics", false),
    GAMEPLAY("gameplay", "Gameplay & Interface", false),
    AUDIO("audio", "Audio & Sound", false),
    ACCESSIBILITY("accessibility", "Accessibility", false),
    RESOURCE_PACKS("resource_packs", "Resource Packs", true),
    SHADERS("shaders", "Shaders", true),
    THIRD_PARTY("third_party", "Mod Integrations", true);

    private final String id;
    private final String defaultDisplayName;
    private final boolean specialPayload;

    SettingCategory(String id, String defaultDisplayName, boolean specialPayload) {
        this.id = id;
        this.defaultDisplayName = defaultDisplayName;
        this.specialPayload = specialPayload;
    }

    public String id() {
        return id;
    }

    public String defaultDisplayName() {
        return defaultDisplayName;
    }

    public String translationKey() {
        return "profilex.category." + id;
    }

    public boolean isSpecialPayload() {
        return specialPayload;
    }

    public static Optional<SettingCategory> fromId(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        for (SettingCategory category : values()) {
            if (category.id.equals(normalized) || category.name().toLowerCase(Locale.ROOT).equals(normalized)) {
                return Optional.of(category);
            }
        }
        return Optional.empty();
    }
}
