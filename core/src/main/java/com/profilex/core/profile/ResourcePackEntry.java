package com.profilex.core.profile;

import java.util.Objects;

/**
 * Snapshot of a resource pack entry and its priority order.
 * Index 0 is highest priority or lowest priority depending on capture convention;
 * ProfileX stores selected packs in Minecraft's bottom-to-top or top-to-bottom list
 * consistently (index 0 = lowest/base, last = highest priority, matching Options/ResourcePackManager).
 */
public record ResourcePackEntry(
        String id,
        String displayName,
        boolean enabled,
        int orderIndex,
        boolean required
) {
    public ResourcePackEntry {
        Objects.requireNonNull(id, "id");
        if (id.isBlank()) {
            throw new IllegalArgumentException("Resource pack id cannot be blank");
        }
        displayName = (displayName == null || displayName.isBlank()) ? id : displayName;
    }
}
