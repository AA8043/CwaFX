package org.a8043.cwaFX.annotations;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a directly declared, no-argument {@code void} instance method on the
 * {@link AppPluginConfig} bean. The method validates the bound configuration
 * for one JAR and may throw an exception to abort application startup.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface AppPluginConfigChecker {
}
