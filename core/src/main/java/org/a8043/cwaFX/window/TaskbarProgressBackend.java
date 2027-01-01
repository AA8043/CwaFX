package org.a8043.cwaFX.window;

import com.sun.jna.Platform;
import javafx.stage.Stage;

/** Platform-specific rendering for a visible window. All calls are on the FX thread. */
interface TaskbarProgressBackend {
    Session open(Stage stage);

    enum State {
        CLEAR, INDETERMINATE, NORMAL
    }

    record Progress(State state, double fraction) {
        static final Progress CLEAR = new Progress(State.CLEAR, 0);
        static final Progress INDETERMINATE = new Progress(State.INDETERMINATE, 0);
    }

    interface Session extends AutoCloseable {
        void apply(Progress progress);

        @Override
        void close();
    }

    static TaskbarProgressBackend current() {
        return Holder.INSTANCE;
    }

    final class Holder {
        private static final Session NO_OP = new Session() {
            @Override
            public void apply(Progress progress) {
            }

            @Override
            public void close() {
            }
        };
        private static final TaskbarProgressBackend INSTANCE = Platform.isWindows()
            ? new WindowsTaskbarProgressBackend() : stage -> NO_OP;

        private Holder() {
        }
    }
}
