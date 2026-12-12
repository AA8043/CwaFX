package org.a8043.cwaFX.commands;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.Value;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/** Scalar parameter schema shared by programmatic calls and the palette. */
@Value
public class CommandParameter {
    String name;
    String label;
    Type type;
    @Getter(AccessLevel.NONE)
    boolean required;
    Object defaultValue;
    List<String> choices;

    public enum Type { STRING, INTEGER, NUMBER, BOOLEAN, ENUM }

    public CommandParameter(String name, String label, Type type, boolean required,
                            Object defaultValue, List<String> choices) {
        requireText(name, "Parameter name");
        requireText(label, "Parameter label");
        Objects.requireNonNull(type, "Parameter type");
        choices = List.copyOf(choices);
        if (type == Type.ENUM) {
            if (choices.isEmpty() || choices.stream().anyMatch(String::isBlank)
                || choices.stream().distinct().count() != choices.size()) {
                throw new IllegalArgumentException("Enum choices must be nonempty, nonblank and unique.");
            }
        } else if (!choices.isEmpty()) {
            throw new IllegalArgumentException("Only enum parameters accept choices.");
        }
        if (defaultValue != null) defaultValue = normalize(type, choices, required, defaultValue);
        this.name = name;
        this.label = label;
        this.type = type;
        this.required = required;
        this.defaultValue = defaultValue;
        this.choices = choices;
    }

    public static CommandParameter getRequired(String name, String label, Type type) {
        return new CommandParameter(name, label, type, true, null, List.of());
    }

    public static CommandParameter optional(String name, String label, Type type, Object defaultValue) {
        return new CommandParameter(name, label, type, false, defaultValue, List.of());
    }

    /** Returns the canonical value: String, Long, Double, Boolean, or null. No string coercion. */
    public Object normalize(Object value) {
        if (value == null) {
            if (required) throw new IllegalArgumentException("command.validation.required");
            return null;
        }
        return normalize(type, choices, required, value);
    }

    /** Parses a text editor value; programmatic callers use typed values instead. */
    public Object parse(String text) {
        if (text.isEmpty() && type != Type.STRING) return normalize(null);
        try {
            return normalize(switch (type) {
                case INTEGER -> new BigDecimal(text).longValueExact();
                case NUMBER -> Double.valueOf(text);
                case BOOLEAN -> {
                    if (!text.equals("true") && !text.equals("false")) throw new IllegalArgumentException();
                    yield Boolean.valueOf(text);
                }
                case STRING, ENUM -> text;
            });
        } catch (RuntimeException failure) {
            if ("command.validation.required".equals(failure.getMessage())) throw failure;
            throw new IllegalArgumentException("command.validation.type");
        }
    }

    private static Object normalize(Type type, List<String> choices, boolean required, Object value) {
        try {
            return switch (type) {
                case STRING -> {
                    if (!(value instanceof String text)) throw new IllegalArgumentException();
                    if (required && text.isBlank()) throw new IllegalArgumentException("command.validation.required");
                    yield text;
                }
                case ENUM -> {
                    if (!(value instanceof String text) || !choices.contains(text)) throw new IllegalArgumentException();
                    yield text;
                }
                case INTEGER -> {
                    if (!(value instanceof Number number)) throw new IllegalArgumentException();
                    yield new BigDecimal(number.toString()).longValueExact();
                }
                case NUMBER -> {
                    if (!(value instanceof Number number) || !Double.isFinite(number.doubleValue())) {
                        throw new IllegalArgumentException();
                    }
                    yield number.doubleValue();
                }
                case BOOLEAN -> {
                    if (!(value instanceof Boolean)) throw new IllegalArgumentException();
                    yield value;
                }
            };
        } catch (RuntimeException failure) {
            if ("command.validation.required".equals(failure.getMessage())) throw failure;
            throw new IllegalArgumentException("command.validation.type");
        }
    }

    static void requireText(String value, String label) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(label + " must not be blank.");
    }

    public boolean getRequired() {
        return required;
    }
}
