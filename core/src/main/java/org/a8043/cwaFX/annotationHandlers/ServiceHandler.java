package org.a8043.cwaFX.annotationHandlers;

import com.google.auto.service.AutoService;
import org.a8043.cwaFX.AppContext;
import org.a8043.cwaFX.BeanKey;
import org.a8043.cwaFX.annotations.bean.Service;
import org.a8043.cwaFX.events.Event;
import org.a8043.cwaFX.events.InitEvent;
import org.a8043.cwaFX.events.NewBeanEvent;

import java.util.*;

@AutoService(AnnotationHandler.class)
public class ServiceHandler implements AnnotationHandler<Service> {
    private static final BeanKey SERVICE_LISTS = new BeanKey(ServiceLists.class, "ServiceLists");

    private record ServiceLists(Map<Class<?>, List<Object>> byInterface) {
    }

    @Override
    public void onEvent(Class<?> clazz, Service annotation, Event event, AppContext context) {
        if (!(event instanceof InitEvent init) || init.getSequence() != 1) {
            return;
        }

        if (serviceLists(context) != null) return;
        Map<Class<?>, List<Object>> byInterface = new LinkedHashMap<>();
        for (Class<?> implementation : context.getClasses().getAnnotatedClasses(Service.class)) {
            Class<?>[] interfaces = implementation.getInterfaces();
            if (interfaces.length == 0) {
                throw new IllegalStateException("Service class must implement at least one interface: "
                    + implementation.getName());
            }
            List<Object> beans = context.getBeans(implementation);
            for (Class<?> serviceInterface : interfaces) {
                byInterface.computeIfAbsent(serviceInterface, type -> new ArrayList<>()).addAll(beans);
            }
        }
        byInterface.replaceAll((type, beans) -> List.copyOf(beans));

        Map<String, List<Class<?>>> aliases = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Class<?> type : byInterface.keySet()) {
            String alias = new BeanKey(List.class, type.getSimpleName() + "Services").getName();
            aliases.computeIfAbsent(alias, name -> new ArrayList<>()).add(type);
        }
        context.addBean(SERVICE_LISTS, new ServiceLists(Map.copyOf(byInterface)));
        aliases.forEach((alias, types) -> {
            if (types.size() == 1 && context.findBeanExact(List.class, alias) == null) {
                context.addBean(new BeanKey(List.class, alias), byInterface.get(types.getFirst()));
            }
        });
    }

    private static ServiceLists serviceLists(AppContext context) {
        return context.findBeanExact(ServiceLists.class, SERVICE_LISTS.getName());
    }

    /** Finds the registered list for an interface, returning null for unknown interfaces. */
    public static List<?> findList(AppContext context, Class<?> serviceInterface) {
        ServiceLists lists = serviceLists(context);
        return lists == null ? null : lists.byInterface().get(serviceInterface);
    }

    static boolean isServiceListRegistration(NewBeanEvent event) {
        return SERVICE_LISTS.equals(event.getKey());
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
