package org.a8043.cwaFX;

import javafx.application.Platform;
import org.a8043.cwaFX.commands.CommandRegistry;
import org.a8043.cwaFX.container.BeanKey;
import org.a8043.cwaFX.i18n.I18n;
import org.a8043.cwaFX.keymapping.KeyMappings;
import org.a8043.cwaFX.navigation.PageRegistry;
import org.a8043.cwaFX.tasks.Tasks;
import org.a8043.cwaFX.window.WindowCreator;

import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.*;

final class CommandTestSupport {
    static void startToolkit() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
            if (!started.await(5, TimeUnit.SECONDS)) throw new AssertionError("Toolkit startup timed out");
        } catch (IllegalStateException alreadyStarted) { }
        onFx(() -> {
            Platform.setImplicitExit(false);
            I18n.load(CommandTestSupport.class, Locale.ENGLISH);
            return null;
        });
    }

    static Fixture fixture(Path directory) throws Exception {
        return onFx(() -> {
            CwaFX app = new CwaFX(CommandTestSupport.class, new String[0]);
            CwaPlatform.markFxAvailable();
            var field = AppConfig.class.getDeclaredField("settingsBaseDir");
            field.setAccessible(true);
            field.set(app.getConfig(), directory.toFile());
            Tasks tasks = new Tasks(app);
            CommandRegistry registry = new CommandRegistry(app, tasks);
            app.getContext().addBean(new BeanKey(CommandRegistry.class, "CommandRegistry"), registry);
            app.getContext().addBean(new BeanKey(PageRegistry.class, "PageRegistry"), new PageRegistry());
            app.getContext().addBean(new BeanKey(KeyMappings.class, "KeyMappings"), new KeyMappings(app));
            return new Fixture(app, tasks, registry, new WindowCreator(app.getContext()));
        });
    }

    record Fixture(CwaFX app, Tasks tasks, CommandRegistry registry, WindowCreator windows) implements AutoCloseable {
        @Override public void close() throws Exception {
            onFx(() -> {
                registry.close();
                tasks.close();
                for (var window : windows.getWindows()) window.dispose();
                return null;
            });
        }
    }

    static <T> T onFx(Callable<T> work) throws Exception {
        if (Platform.isFxApplicationThread()) return work.call();
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(25, TimeUnit.SECONDS);
    }

    static <T> T await(CompletionStage<T> result) throws Exception {
        return result.toCompletableFuture().get(5, TimeUnit.SECONDS);
    }
}
