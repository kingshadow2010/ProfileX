package com.profilex.core.capture;

import com.profilex.core.profile.SettingCategory;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Registry of known setting definitions for the active Minecraft target.
 */
public final class SettingRegistry {
    private final Map<String, SettingDefinition> definitions = new LinkedHashMap<>();

    public void register(SettingDefinition definition) {
        definitions.put(definition.id(), definition);
    }

    public void registerAll(Collection<SettingDefinition> defs) {
        defs.forEach(this::register);
    }

    public Optional<SettingDefinition> find(String id) {
        return Optional.ofNullable(definitions.get(id));
    }

    public List<SettingDefinition> byCategory(SettingCategory category) {
        return definitions.values().stream()
                .filter(d -> d.category() == category)
                .toList();
    }

    public Map<String, SettingDefinition> all() {
        return Collections.unmodifiableMap(definitions);
    }

    public static SettingCategory inferCategoryFromId(String settingId) {
        if (settingId == null) return SettingCategory.GAMEPLAY;
        int dot = settingId.indexOf('.');
        if (dot > 0) {
            String prefix = settingId.substring(0, dot);
            if ("keybind".equals(prefix) || "controls".equals(prefix)) {
                return SettingCategory.CONTROLS;
            }
            Optional<SettingCategory> cat = SettingCategory.fromId(prefix);
            if (cat.isPresent()) {
                return cat.get();
            }
        }
        return SettingCategory.GAMEPLAY;
    }
}
