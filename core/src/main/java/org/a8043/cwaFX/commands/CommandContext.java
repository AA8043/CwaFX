package org.a8043.cwaFX.commands;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.Value;
import org.a8043.cwaFX.window.Window;

/** Explicit invocation target. A missing window never resolves to an arbitrary active window. */
@Value
public class CommandContext {
    Window window;
    @Getter(AccessLevel.NONE)
    boolean confirmed;

    public static final CommandContext EMPTY = new CommandContext(null, false);

    public CommandContext(Window window, boolean confirmed) {
        this.window = window;
        this.confirmed = confirmed;
    }

    public CommandContext(Window window) {
        this(window, false);
    }

    public CommandContext withConfirmation() {
        return new CommandContext(window, true);
    }

    public boolean getConfirmed() {
        return confirmed;
    }
}
