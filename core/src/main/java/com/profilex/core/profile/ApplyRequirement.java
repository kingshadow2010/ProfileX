package com.profilex.core.profile;

/**
 * Operational requirement for applying a setting change safely.
 */
public enum ApplyRequirement {
    IMMEDIATE("immediate"),
    SCREEN_TRANSITION("screen_transition"),
    RESOURCE_RELOAD("resource_reload"),
    DISPLAY_REINIT("display_reinit"),
    RESTART_REQUIRED("restart_required");

    private final String id;

    ApplyRequirement(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public String translationKey() {
        return "profilex.requirement." + id;
    }
}
