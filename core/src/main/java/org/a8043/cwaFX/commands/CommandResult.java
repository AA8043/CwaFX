package org.a8043.cwaFX.commands;

import java.util.Map;

/** Operational failures are values, not exceptional completions. Details never contain exception messages. */
public record CommandResult(Code code, Object value, Map<String, String> parameterErrors) {
    public enum Code {
        SUCCESS, NOT_FOUND, INVALID_ARGUMENTS, UNAVAILABLE, BUSY, CONFIRMATION_REQUIRED,
        CANCELLED, FAILED, CLOSED
    }

    public CommandResult { parameterErrors = Map.copyOf(parameterErrors); }
    public boolean succeeded() { return code == Code.SUCCESS; }
    public String messageKey() { return "command.result." + code.name(); }
    public static CommandResult of(Code code) { return new CommandResult(code, null, Map.of()); }
    public static CommandResult success(Object value) { return new CommandResult(Code.SUCCESS, value, Map.of()); }
}
