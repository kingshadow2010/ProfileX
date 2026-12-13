package com.profilex.core.profile;

import com.google.gson.JsonElement;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Immutable, typed representation of a setting value.
 * Preserves unknown JSON payloads safely for forward compatibility.
 */
public final class SettingValue {

    public record KeybindData(String inputType, int code, String boundKeyName, List<String> modifiers) {
        public KeybindData {
            inputType = inputType == null ? "key.keyboard" : inputType;
            boundKeyName = boundKeyName == null ? "" : boundKeyName;
            modifiers = modifiers == null ? List.of() : List.copyOf(modifiers);
        }

        public String toDisplayString() {
            if (boundKeyName != null && !boundKeyName.isBlank()) {
                if (!modifiers.isEmpty()) {
                    return String.join("+", modifiers) + "+" + boundKeyName;
                }
                return boundKeyName;
            }
            if ("key.keyboard".equals(inputType) && code == -1) {
                return "Unbound";
            }
            return inputType + ":" + code;
        }
    }

    private final SettingType type;
    private final Boolean boolValue;
    private final Integer intValue;
    private final Double doubleValue;
    private final String stringValue;
    private final KeybindData keybindValue;
    private final List<String> listValue;
    private final JsonElement rawJson;

    private SettingValue(
            SettingType type,
            Boolean boolValue,
            Integer intValue,
            Double doubleValue,
            String stringValue,
            KeybindData keybindValue,
            List<String> listValue,
            JsonElement rawJson) {
        this.type = Objects.requireNonNull(type, "type");
        this.boolValue = boolValue;
        this.intValue = intValue;
        this.doubleValue = doubleValue;
        this.stringValue = stringValue;
        this.keybindValue = keybindValue;
        this.listValue = listValue == null ? null : Collections.unmodifiableList(listValue);
        this.rawJson = rawJson == null ? null : rawJson.deepCopy();
    }

    public static SettingValue ofBoolean(boolean value) {
        return new SettingValue(SettingType.BOOLEAN, value, null, null, null, null, null, null);
    }

    public static SettingValue ofInt(int value) {
        return new SettingValue(SettingType.INTEGER, null, value, null, null, null, null, null);
    }

    public static SettingValue ofDouble(double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Double setting value must be finite: " + value);
        }
        return new SettingValue(SettingType.DOUBLE, null, null, value, null, null, null, null);
    }

    public static SettingValue ofString(String value) {
        return new SettingValue(SettingType.STRING, null, null, null, Objects.requireNonNull(value, "value"), null, null, null);
    }

    public static SettingValue ofEnum(String enumId) {
        return new SettingValue(SettingType.ENUM, null, null, null, Objects.requireNonNull(enumId, "enumId"), null, null, null);
    }

    public static SettingValue ofKeybind(KeybindData keybind) {
        return new SettingValue(SettingType.KEYBIND, null, null, null, null, Objects.requireNonNull(keybind, "keybind"), null, null);
    }

    public static SettingValue ofStringList(List<String> values) {
        return new SettingValue(SettingType.STRING_LIST, null, null, null, null, null, List.copyOf(values), null);
    }

    public static SettingValue ofUnknown(JsonElement rawJson) {
        return new SettingValue(SettingType.UNKNOWN, null, null, null, null, null, null, Objects.requireNonNull(rawJson, "rawJson"));
    }

    public SettingType type() {
        return type;
    }

    public boolean asBoolean() {
        if (type != SettingType.BOOLEAN || boolValue == null) {
            throw new IllegalStateException("SettingValue is not BOOLEAN: " + type);
        }
        return boolValue;
    }

    public int asInt() {
        if (type == SettingType.INTEGER && intValue != null) {
            return intValue;
        }
        if (type == SettingType.DOUBLE && doubleValue != null) {
            return (int) Math.round(doubleValue);
        }
        throw new IllegalStateException("SettingValue is not INTEGER: " + type);
    }

    public double asDouble() {
        if (type == SettingType.DOUBLE && doubleValue != null) {
            return doubleValue;
        }
        if (type == SettingType.INTEGER && intValue != null) {
            return intValue.doubleValue();
        }
        throw new IllegalStateException("SettingValue is not DOUBLE: " + type);
    }

    public String asString() {
        if ((type == SettingType.STRING || type == SettingType.ENUM) && stringValue != null) {
            return stringValue;
        }
        throw new IllegalStateException("SettingValue is not STRING/ENUM: " + type);
    }

    public KeybindData asKeybind() {
        if (type != SettingType.KEYBIND || keybindValue == null) {
            throw new IllegalStateException("SettingValue is not KEYBIND: " + type);
        }
        return keybindValue;
    }

    public List<String> asStringList() {
        if (type != SettingType.STRING_LIST || listValue == null) {
            throw new IllegalStateException("SettingValue is not STRING_LIST: " + type);
        }
        return listValue;
    }

    public JsonElement rawJson() {
        return rawJson == null ? null : rawJson.deepCopy();
    }

    public String toDisplayString() {
        return switch (type) {
            case BOOLEAN -> boolValue ? "ON" : "OFF";
            case INTEGER -> String.valueOf(intValue);
            case DOUBLE -> String.format(java.util.Locale.ROOT, "%.3f", doubleValue).replaceAll("0+$", "").replaceAll("\\.$", "");
            case STRING, ENUM -> stringValue;
            case KEYBIND -> keybindValue.toDisplayString();
            case STRING_LIST -> "[" + String.join(", ", listValue) + "]";
            case UNKNOWN -> rawJson == null ? "<unknown>" : rawJson.toString();
        };
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SettingValue that)) return false;
        if (type != that.type) return false;
        return switch (type) {
            case BOOLEAN -> Objects.equals(boolValue, that.boolValue);
            case INTEGER -> Objects.equals(intValue, that.intValue);
            case DOUBLE -> doubleValue != null && that.doubleValue != null
                    && Math.abs(doubleValue - that.doubleValue) < 1e-9;
            case STRING, ENUM -> Objects.equals(stringValue, that.stringValue);
            case KEYBIND -> Objects.equals(keybindValue, that.keybindValue);
            case STRING_LIST -> Objects.equals(listValue, that.listValue);
            case UNKNOWN -> Objects.equals(rawJson, that.rawJson);
        };
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, boolValue, intValue, doubleValue == null ? null : Math.round(doubleValue * 1e6),
                stringValue, keybindValue, listValue, rawJson);
    }

    @Override
    public String toString() {
        return "SettingValue{" + type + "=" + toDisplayString() + "}";
    }
}
