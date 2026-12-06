package org.a8043.cwaFX.commands;

import java.util.List;
import java.util.Objects;

/** Immutable public metadata; does not expose executable callbacks. Titles are display text. */
public record CommandDescriptor(String id, String title, String description, List<String> keywords,
                                List<CommandParameter> parameters, ExecutionThread thread,
                                boolean requiresConfirmation) {
    public enum ExecutionThread { FX, BACKGROUND }

    public CommandDescriptor {
        CommandParameter.requireText(id, "Command ID");
        CommandParameter.requireText(title, "Command title");
        Objects.requireNonNull(description, "Description");
        Objects.requireNonNull(thread, "Execution thread");
        keywords = List.copyOf(keywords);
        parameters = List.copyOf(parameters);
        if (parameters.stream().map(CommandParameter::name).distinct().count() != parameters.size()) {
            throw new IllegalArgumentException("Parameter names must be unique.");
        }
    }
}
