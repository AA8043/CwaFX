package org.a8043.cwaFX.annotationhandlers;

import cn.hutool.core.io.resource.ResourceUtil;
import com.google.auto.service.AutoService;
import javafx.fxml.FXMLLoader;
import org.a8043.cwaFX.AppContext;
import org.a8043.cwaFX.annotations.view.FxmlView;
import org.a8043.cwaFX.container.BeanLifecycle;
import org.a8043.cwaFX.events.Event;
import org.a8043.cwaFX.events.NewBeanEvent;
import org.a8043.cwaFX.i18n.I18n;
import org.a8043.cwaFX.internal.plugin.PluginClassLoader;
import org.a8043.cwaFX.navigation.PageDefinition;
import org.a8043.cwaFX.navigation.PageRegistry;
import org.a8043.cwaFX.spi.AnnotationHandler;

import java.io.FileNotFoundException;
import java.net.URL;
import java.util.Set;

@AutoService(AnnotationHandler.class)
public class FxmlViewHandler implements AnnotationHandler<FxmlView> {
    @Override
    public void onEvent(Class<?> clazz, FxmlView annotation, Event event, AppContext context) {
        if (!(event instanceof NewBeanEvent beanEvent) || !beanEvent.getKey().getClazz().equals(clazz)) return;

        String path = annotation.fxml();
        String resource = path.isEmpty() ? clazz.getSimpleName() + ".fxml" : path.startsWith("/") ? path : "/" + path;
        URL url = path.isEmpty() || clazz.getClassLoader() instanceof PluginClassLoader
            ? clazz.getResource(resource) : ResourceUtil.getResource(path);
        String name = annotation.value().isEmpty()
            ? (beanEvent.getKey().getName() == null || beanEvent.getKey().getName().isEmpty()
            ? clazz.getSimpleName() : beanEvent.getKey().getName()) + "Node"
            : annotation.value();
        PageRegistry registry = context.getBean(PageRegistry.class, "PageRegistry");
        Object templateController = beanEvent.getObject();
        PageDefinition template = context.runOnFxThread(() -> loadPage(name, url, clazz, resource, templateController));

        context.registerFxmlPage(registry, name, template.getNode(), () -> context.runOnFxThread(() -> {
            Object controller = context.createPageBean(clazz);
            try {
                BeanLifecycle.preparePageBean(clazz, controller, context);
                PageDefinition page = loadPage(name, url, clazz, resource, controller);
                return new PageDefinition(page.getName(), page.getNode(), page.getController(),
                    () -> BeanLifecycle.destroyPageBean(clazz, controller));
            } catch (RuntimeException | Error failure) {
                try {
                    BeanLifecycle.destroyPageBean(clazz, controller);
                } catch (RuntimeException | Error cleanup) {
                    if (cleanup != failure) failure.addSuppressed(cleanup);
                }
                throw failure;
            }
        }));
    }

    private static PageDefinition loadPage(String name, URL url, Class<?> type, String resource, Object controller) {
        try {
            FXMLLoader loader = new FXMLLoader(url);
            loader.setResources(I18n.getBundle());
            loader.setControllerFactory(_ -> controller);
            if (type.getClassLoader() instanceof PluginClassLoader plugin) {
                loader.setClassLoader(plugin);
                // Opening through the class loader lets it release the JAR on shutdown.
                try (var input = type.getResourceAsStream(resource)) {
                    if (input == null) throw new FileNotFoundException(resource);
                    return new PageDefinition(name, loader.load(input), controller);
                }
            }
            return new PageDefinition(name, loader.load(), controller);
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to load FXML page '" + name + "'", exception);
        }
    }

    @Override
    public Class<FxmlView> getType() {
        return FxmlView.class;
    }

    @Override
    public Set<Class<? extends Event>> getEventTypes() {
        return Set.of(NewBeanEvent.class);
    }
}
