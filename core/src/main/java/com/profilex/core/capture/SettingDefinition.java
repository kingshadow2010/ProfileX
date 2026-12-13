package com.profilex.core.capture;

import com.profilex.core.profile.ApplyRequirement;
import com.profilex.core.profile.SettingCategory;
import com.profilex.core.profile.SettingType;
import com.profilex.core.profile.SettingValue;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Metadata and validation rules for a single setting supported by ProfileX.
 */
public final class SettingDefinition {
    private final String id;
    private final SettingCategory category;
    private final SettingType type;
    private final String displayName;
    private final ApplyRequirement applyRequirement;
    private final Double minValue;
    private final Double maxValue;
    private final Set<String> allowedEnumValues;

    public SettingDefinition(
            String id,
            SettingCategory category,
            SettingType type,
            String displayName,
            ApplyRequirement applyRequirement,
            Double minValue,
            Double maxValue,
            Set<String> allowedEnumValues) {
        this.id = Objects.requireNonNull(id, "id");
        this.category = Objects.requireNonNull(category, "category");
        this.type = Objects.requireNonNull(type, "type");
        this.displayName = displayName == null || displayName.isBlank() ? id : displayName;
        this.applyRequirement = Objects.requireNonNull(applyRequirement, "applyRequirement");
        this.minValue = minValue;
        this.maxValue = maxValue;
        this.allowedEnumValues = allowedEnumValues == null ? Set.of() : Set.copyOf(allowedEnumValues);
    }

    public static SettingDefinition bool(String id, SettingCategory category, String displayName, ApplyRequirement req) {
        return new SettingDefinition(id, category, SettingType.BOOLEAN, displayName, req, null, null, Set.of());
    }

    public static SettingDefinition integer(String id, SettingCategory category, String displayName, ApplyRequirement req, int min, int max) {
        return new SettingDefinition(id, category, SettingType.INTEGER, displayName, req, (double) min, (double) max, Set.of());
    }

    public static SettingDefinition dbl(String id, SettingCategory category, String displayName, ApplyRequirement req, double min, double max) {
        return new SettingDefinition(id, category, SettingType.DOUBLE, displayName, req, min, max, Set.of());
    }

    public static SettingDefinition enumeration(String id, SettingCategory category, String displayName, ApplyRequirement req, String... allowed) {
        return new SettingDefinition(id, category, SettingType.ENUM, displayName, req, null, null, Set.of(allowed));
    }

    public static SettingDefinition string(String id, SettingCategory category, String displayName, ApplyRequirement req) {
        return new SettingDefinition(id, category, SettingType.STRING, displayName, req, null, null, Set.of());
    }

    public static SettingDefinition keybind(String id, String displayName) {
        return new SettingDefinition(id, SettingCategory.CONTROLS, SettingType.KEYBIND, displayName, ApplyRequirement.IMMEDIATE, null, null, Set.of());
    }

    public String id() {
        return id;
    }

    public SettingCategory category() {
        return category;
    }

    public SettingType type() {
        return type;
    }

    public String displayName() {
        return displayName;
    }

    public String translationKey() {
        return "profilex.setting." + id;
    }

    public ApplyRequirement applyRequirement() {
        return applyRequirement;
    }

    public Optional<String> validate(SettingValue value) {
        if (value == null) {
            return Optional.of("Value is null");
        }
        if (value.type() != type) {
            return Optional.of("Type mismatch: expected " + type + " but got " + value.type());
        }
        return switch (type) {
            case INTEGER -> {
                int v = value.asInt();
                if (minValue != null && v < minValue) {
                    yield Optional.of("Value " + v + " is below minimum " + minValue.intValue());
                }
                if (maxValue != null && v > maxValue) {
                    yield Optional.of("Value " + v + " exceeds maximum " + maxValue.intValue());
                }
                yield Optional.empty();
            }
            case DOUBLE -> {
                double v = value.asDouble();
                if (!Double.isFinite(v)) {
                    yield Optional.of("Value must be finite");
                }
                if (minValue != null && v < minValue - 1e-9) {
                    yield Optional.of("Value " + v + " is below minimum " + minValue);
                }
                if (maxValue != null && v > maxValue + 1e-9) {
                    yield Optional.of("Value " + v + " exceeds maximum " + maxValue);
                }
                yield Optional.empty();
            }
            case ENUM -> {
                if (!allowedEnumValues.isEmpty() && !allowedEnumValues.contains(value.asString())) {
                    yield Optional.of("Unsupported enum value '" + value.asString() + "' (allowed: "
                            + String.join(", ", List.copyOf(allowedEnumValues)) + ")");
                }
                yield Optional.empty();
            }
            case KEYBIND -> {
                SettingValue.KeybindData kb = value.asKeybind();
                if (kb.code() < -1 || kb.code() > 10000) {
                    yield Optional.of("Invalid key code: " + kb.code());
                }
                yield Optional.empty();
            }
            default -> Optional.empty();
        };
    }
}
