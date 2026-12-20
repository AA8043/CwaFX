package org.a8043.cwaFX.components.form;

import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import org.a8043.cwaFX.CwaFX;
import org.a8043.cwaFX.container.BeanKey;
import org.a8043.cwaFX.i18n.I18n;
import org.a8043.cwaFX.tasks.Tasks;

import java.util.Locale;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.assertTrue;

final class FormTestSupport {
    static void startToolkit() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
            assertTrue(started.await(10, TimeUnit.SECONDS));
        } catch (IllegalStateException alreadyStarted) { }
        onFx(() -> {
            Platform.setImplicitExit(false);
            var load = I18n.class.getDeclaredMethod("load", Class.class, Locale.class);
            load.setAccessible(true);
            load.invoke(null, FormTestSupport.class, Locale.ENGLISH);
            return null;
        });
    }

    static <T> T onFx(Callable<T> work) throws Exception {
        if (Platform.isFxApplicationThread()) return work.call();
        FutureTask<T> future = new FutureTask<>(work);
        Platform.runLater(future);
        return future.get(10, TimeUnit.SECONDS);
    }

    static CompletableFuture<FormSubmitResult> completion(Form form) {
        CompletableFuture<FormSubmitResult> future = new CompletableFuture<>();
        form.lastResultProperty().addListener(new ChangeListener<>() {
            @Override
            public void changed(ObservableValue<? extends FormSubmitResult> value,
                                          FormSubmitResult old, FormSubmitResult result) {
                if (result != null) {
                    value.removeListener(this);
                    future.complete(result);
                }
            }
        });
        return future;
    }

    static Fixture fixture() throws Exception {
        return fixture(true);
    }

    static Fixture fixture(boolean cancelOnShutdown) throws Exception {
        return onFx(() -> {
            CwaFX app = new CwaFX(FormTestSupport.class, new String[0]);
            var cancel = app.getConfig().getClass().getDeclaredField("cancelTasksOnShutdown");
            cancel.setAccessible(true);
            cancel.set(app.getConfig(), cancelOnShutdown);
            Tasks tasks = new Tasks(app);
            app.getContext().addBean(new BeanKey(Tasks.class, "Tasks"), tasks);
            return new Fixture(tasks);
        });
    }

    record Fixture(Tasks tasks) implements AutoCloseable {
        @Override public void close() throws Exception {
            onFx(() -> { tasks.close(); return null; });
        }
    }
}
