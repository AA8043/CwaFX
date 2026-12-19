package org.a8043.cwaFX.events;

import lombok.EqualsAndHashCode;
import lombok.Value;

@EqualsAndHashCode(callSuper = true)
@Value
public class InitEvent extends Event {
    /**
     * The startup phase reported by this event. {@link org.a8043.cwaFX.CwaFX CwaFX} dispatches
     * these phases in order after starting JavaFX and registering the scanned classes.
     *
     * <ul>
     *   <li>{@code 0} — Bean creation. The container creates or reuses the singleton instance of
     *       each scanned {@link org.a8043.cwaFX.annotations.bean.Bean @Bean} type. Each newly created
     *       instance triggers a {@link NewBeanEvent}, which lets handlers attempt field injection and
     *       register applicable {@link org.a8043.cwaFX.annotations.view.FxmlView @FxmlView} pages.</li>
     *   <li>{@code 1} — Dependency injection and configuration. The framework injects
     *       {@link org.a8043.cwaFX.annotations.bean.Autowired @Autowired} fields on existing beans,
     *       groups {@link org.a8043.cwaFX.annotations.bean.Service @Service} instances by interface
     *       for list injection, and loads persisted values into
     *       {@link org.a8043.cwaFX.annotations.Settings @Settings} beans. Dependencies that are still
     *       missing remain pending and can be resolved when matching beans are registered.</li>
     *   <li>{@code 2} — Bean initialization. The framework invokes
     *       {@link org.a8043.cwaFX.annotations.bean.Initialize @Initialize} methods on existing bean
     *       instances. After the event handlers and listeners return, the container checks for
     *       unresolved required injections and initializes any remaining beans registered during
     *       startup before marking the container ready. Unresolved required injections fail startup.</li>
     *   <li>{@code 3} — Startup finalization. Framework event listeners receive the final startup
     *       notification with the container ready. Once this event has been dispatched, the startup
     *       sequence delivers queued user events in order and completes startup progress reporting
     *       if enabled.</li>
     * </ul>
     */
    int sequence;
}
