package org.a8043.cwaFX.container;

import org.a8043.cwaFX.AppContext;
import org.a8043.cwaFX.annotations.bean.Service;

import java.util.*;

/**
 * Builds immutable startup service lists and their unambiguous bean aliases.
 */
public final class ServiceRegistry {
    private static final BeanKey SERVICE_LISTS = new BeanKey(ServiceLists.class, "ServiceLists");

    private record ServiceLists(Map<Class<?>, List<Object>> byInterface) {
    }

    private ServiceRegistry() {
    }

    public static void initialize(AppContext context) {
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

    /**
     * Returns null until service lists are registered or for an unknown interface.
     */
    public static List<?> findList(AppContext context, Class<?> serviceInterface) {
        ServiceLists lists = serviceLists(context);
        return lists == null ? null : lists.byInterface().get(serviceInterface);
    }

    public static boolean isServiceListRegistration(BeanKey key) {
        return SERVICE_LISTS.equals(key);
    }
}
