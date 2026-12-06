package org.a8043.cwaFX.commands;

import org.a8043.cwaFX.window.Window;

/** Explicit invocation target. A missing window never resolves to an arbitrary active window. */
public record CommandContext(Window window, boolean confirmed) {
    public static final CommandContext EMPTY = new CommandContext(null, false);

    public CommandContext(Window window) {
        this(window, false);
    }

    public CommandContext withConfirmation() {
        return new CommandContext(window, true);
    }
}
