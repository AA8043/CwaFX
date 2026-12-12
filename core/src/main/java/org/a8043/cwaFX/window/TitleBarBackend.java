package org.a8043.cwaFX.window;

import com.sun.jna.Platform;

import java.util.Set;

/**
 * Platform boundary: no native handle types or scene graph access in a session.
 */
interface TitleBarBackend {
    TitleBarCapabilities capabilities();

    Session install(long handle, TitleBarAppearance appearance);

    interface Session extends AutoCloseable {
        void apply(TitleBarAppearance appearance);

        @Override
        void close();
    }

    static TitleBarBackend current() {
        return Holder.INSTANCE;
    }

    final class Holder {
        private static final TitleBarBackend INSTANCE = Platform.isWindows()
            ? new WindowsTitleBarBackend() : new TitleBarBackend() {
            private final TitleBarCapabilities capabilities = new TitleBarCapabilities(
                Set.of(TitleBarMode.SYSTEM), Set.of());

            public TitleBarCapabilities capabilities() {
                return capabilities;
            }

            public Session install(long handle, TitleBarAppearance appearance) {
                throw new UnsupportedOperationException("Native title bars are currently supported on Windows 10/11 only.");
            }
        };

        private Holder() {
        }
    }
}
