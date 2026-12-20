package org.a8043.cwaFX.annotationhandlers;

import com.google.auto.service.AutoService;
import org.a8043.cwaFX.AppContext;
import org.a8043.cwaFX.annotations.bean.Service;
import org.a8043.cwaFX.container.ServiceRegistry;
import org.a8043.cwaFX.events.Event;
import org.a8043.cwaFX.events.InitEvent;
import org.a8043.cwaFX.spi.AnnotationHandler;

import java.util.Set;

@AutoService(AnnotationHandler.class)
public class ServiceHandler implements AnnotationHandler<Service> {
    @Override
    public void onEvent(Class<?> clazz, Service annotation, Event event, AppContext context) {
        if (event instanceof InitEvent init && init.getSequence() == 1) {
            ServiceRegistry.initialize(context);
        }
    }

    @Override
    public Class<Service> getType() {
        return Service.class;
    }

    @Override
    public Set<Class<? extends Event>> getEventTypes() {
        return Set.of(InitEvent.class);
    }
}
