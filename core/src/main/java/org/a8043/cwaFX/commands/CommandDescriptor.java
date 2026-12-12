package org.a8043.cwaFX.commands;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.Value;

import java.util.List;
import java.util.Objects;

/** Immutable public metadata; does not expose executable callbacks. Titles are display text. */
@Value
public class CommandDescriptor {
    String id;
    String title;
    String description;
    List<String> keywords;
    List<CommandParameter> parameters;
    ExecutionThread thread;
    @Getter(AccessLevel.NONE)
    boolean requiresConfirmation;

    public enum ExecutionThread {FX, BACKGROUND}

    public CommandDescriptor(String id, String title, String description, List<String> keywords,
                             List<CommandParameter> parameters, ExecutionThread thread,
                             boolean requiresConfirmation) {
        CommandParameter.requireText(id, "Command ID");
        CommandParameter.requireText(title, "Command title");
        Objects.requireNonNull(description, "Description");
        Objects.requireNonNull(thread, "Execution thread");
        keywords = List.copyOf(keywords);
        parameters = List.copyOf(parameters);
        if (parameters.stream().map(CommandParameter::getName).distinct().count() != parameters.size()) {
            throw new IllegalArgumentException("Parameter names must be unique.");
        }
        this.id = id;
        this.title = title;
        this.description = description;
        this.keywords = keywords;
        this.parameters = parameters;
        this.thread = thread;
        this.requiresConfirmation = requiresConfirmation;
    }

    public boolean getRequiresConfirmation() {
        return requiresConfirmation;
    }
}
