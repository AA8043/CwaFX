package org.a8043.cwaFX;

import org.a8043.cwaFX.annotations.bean.Autowired;
import org.a8043.cwaFX.annotations.bean.Bean;
import org.a8043.cwaFX.annotations.bean.Service;
import org.a8043.cwaFX.container.BeanKey;
import org.a8043.cwaFX.events.InitEvent;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ServiceHandlerTest {
    @Test
    void aggregatesRegisteredImplementationsAndInjectsTheirInterfaceList() {
        CwaFX cwaFX = new CwaFX(ServiceHandlerTest.class, new String[0]);
        AppContext context = cwaFX.getContext();
        register(context, FirstGreetingService.class, SecondGreetingService.class, GreetingConsumer.class);

        FirstGreetingService first = new FirstGreetingService();
        SecondGreetingService second = new SecondGreetingService();
        GreetingConsumer consumer = new GreetingConsumer();
        context.addBean(new BeanKey(FirstGreetingService.class, "firstGreetingService"), first);
        context.addBean(new BeanKey(SecondGreetingService.class, "secondGreetingService"), second);
        context.addBean(new BeanKey(GreetingConsumer.class, "greetingConsumer"), consumer);

        cwaFX.notifyEvent(new InitEvent(1));

        List<?> services = context.getBean(List.class, "GreetingServiceServices");
        assertEquals(2, services.size());
        assertTrue(services.contains(first) && services.contains(second));
        assertSame(services, consumer.services);
    }

    @Test
    void registersEachDirectInterfaceListAndCreatesEmptyLists() {
        CwaFX cwaFX = new CwaFX(ServiceHandlerTest.class, new String[0]);
        AppContext context = cwaFX.getContext();
        register(context, MultiService.class, EmptyService.class);

        MultiService service = new MultiService();
        context.addBean(new BeanKey(MultiService.class, "multiService"), service);

        cwaFX.notifyEvent(new InitEvent(1));

        assertEquals(List.of(service), context.getBean(List.class, "GreetingServiceServices"));
        assertEquals(List.of(service), context.getBean(List.class, "AuditableServices"));
        assertTrue(context.getBean(List.class, "EmptyServiceContractServices").isEmpty());
    }

    @Test
    void injectsAServiceListAfterItIsRegisteredWhenTheFieldHasNoExplicitName() {
        CwaFX cwaFX = new CwaFX(ServiceHandlerTest.class, new String[0]);
        AppContext context = cwaFX.getContext();
        register(context, FirstGreetingService.class, ImplicitGreetingConsumer.class);

        FirstGreetingService service = new FirstGreetingService();
        ImplicitGreetingConsumer consumer = new ImplicitGreetingConsumer();
        context.addBean(new BeanKey(FirstGreetingService.class, "firstGreetingService"), service);
        context.addBean(new BeanKey(ImplicitGreetingConsumer.class, "implicitGreetingConsumer"), consumer);

        cwaFX.notifyEvent(new InitEvent(1));

        assertEquals(List.of(service), consumer.services());
    }

    @Test
    void rejectsServicesWithoutDirectInterfacesDuringSecondInitialization() {
        CwaFX cwaFX = new CwaFX(ServiceHandlerTest.class, new String[0]);
        AppContext context = cwaFX.getContext();
        register(context, InvalidService.class);

        IllegalStateException exception = assertThrows(IllegalStateException.class,
            () -> cwaFX.notifyEvent(new InitEvent(1)));

        assertTrue(exception.getMessage().contains(InvalidService.class.getName()));
    }

    @Test
    void isolatesInterfacesWithTheSameSimpleNameAndInjectsByType() {
        CwaFX cwaFX = new CwaFX(ServiceHandlerTest.class, new String[0]);
        AppContext context = cwaFX.getContext();
        register(context, Primary.class, Secondary.class, CollisionConsumer.class);
        Primary primary = new Primary();
        Secondary secondary = new Secondary();
        CollisionConsumer consumer = new CollisionConsumer();
        context.addBean(new BeanKey(Primary.class, "primary"), primary);
        context.addBean(new BeanKey(Secondary.class, "secondary"), secondary);
        context.addBean(new BeanKey(CollisionConsumer.class, "consumer"), consumer);

        cwaFX.notifyEvent(new InitEvent(1));

        assertNull(context.findBeanExact(List.class, "ContractServices"));
        assertEquals(List.of(primary), context.getServices(PrimaryTypes.Contract.class));
        assertEquals(List.of(secondary), context.getServices(SecondaryTypes.Contract.class));
        assertSame(context.getServices(PrimaryTypes.Contract.class), consumer.primary);
        assertSame(context.getServices(SecondaryTypes.Contract.class), consumer.secondary);
    }

    private static void register(AppContext context, Class<?>... classes) {
        Arrays.stream(classes).forEach(clazz -> context.getClasses().register(clazz,
            Arrays.stream(clazz.getAnnotations()).toList()));
    }

    interface GreetingService {
    }

    interface Auditable {
    }

    interface EmptyServiceContract {
    }

    interface PrimaryTypes {
        interface Contract {
        }
    }

    interface SecondaryTypes {
        interface Contract {
        }
    }

    @Service
    static class Primary implements PrimaryTypes.Contract {
    }

    @Service
    static class Secondary implements SecondaryTypes.Contract {
    }

    @Bean
    static class CollisionConsumer {
        @Autowired
        private List<PrimaryTypes.Contract> primary;
        @Autowired
        private List<SecondaryTypes.Contract> secondary;
    }

    @Bean
    @Service
    static class FirstGreetingService implements GreetingService {
    }

    @Bean
    @Service
    static class SecondGreetingService implements GreetingService {
    }

    @Bean
    @Service
    static class MultiService implements GreetingService, Auditable {
    }

    @Service
    static class EmptyService implements EmptyServiceContract {
    }

    @Service
    static class InvalidService {
    }

    @Bean
    static class GreetingConsumer {
        @Autowired(name = "GreetingServiceServices")
        private List<?> services;
    }

    @Bean
    static class ImplicitGreetingConsumer {
        @Autowired
        private List<?> greetingServiceServices;

        private List<?> services() {
            return greetingServiceServices;
        }
    }
}
