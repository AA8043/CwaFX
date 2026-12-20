package org.a8043.cwaFX.annotations;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks the host application's configuration type for plugin JARs.
 * Declare exactly one type when plugins are enabled. It must be a concrete
 * {@link org.a8043.cwaFX.annotations.bean.Bean @Bean(single = false)} with a public
 * no-argument constructor. The application creates an instance named after each
 * JAR file and binds its root {@code plugin.json} during startup.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface AppPluginConfig {
}
