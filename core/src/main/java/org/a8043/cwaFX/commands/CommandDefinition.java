package org.a8043.cwaFX.commands;

import lombok.Value;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

/** Explicit registration. Availability runs on FX; the handler runs on its declared thread. */
@Value
public class CommandDefinition {
    CommandDescriptor descriptor;
    Predicate<CommandContext> available;
    Handler handler;

    @FunctionalInterface
    public interface Handler {
        Object execute(CommandContext context, Map<String, Object> arguments) throws Exception;
    }

    public CommandDefinition(CommandDescriptor descriptor, Predicate<CommandContext> available, Handler handler) {
        Objects.requireNonNull(descriptor, "Descriptor");
        Objects.requireNonNull(available, "Availability predicate");
        Objects.requireNonNull(handler, "Handler");
        this.descriptor = descriptor;
        this.available = available;
        this.handler = handler;
    }

    public static Builder builder(String id, String title) { return new Builder(id, title); }

    public static final class Builder {
        private final String id;
        private final String title;
        private String description = "";
        private List<String> keywords = List.of();
        private List<CommandParameter> parameters = List.of();
        private CommandDescriptor.ExecutionThread thread = CommandDescriptor.ExecutionThread.FX;
        private boolean confirmation;
        private Predicate<CommandContext> available = _ -> true;

        private Builder(String id, String title) { this.id = id; this.title = title; }
        public Builder description(String value) { description = value; return this; }
        public Builder keywords(String... value) { keywords = List.of(value); return this; }
        public Builder parameters(CommandParameter... value) { parameters = List.of(value); return this; }
        public Builder background() { thread = CommandDescriptor.ExecutionThread.BACKGROUND; return this; }
        public Builder requiresConfirmation() { confirmation = true; return this; }
        public Builder availableWhen(Predicate<CommandContext> value) { available = value; return this; }
        public CommandDefinition handler(Handler value) {
            return new CommandDefinition(new CommandDescriptor(id, title, description, keywords, parameters,
                thread, confirmation), available, value);
        }
    }
}
