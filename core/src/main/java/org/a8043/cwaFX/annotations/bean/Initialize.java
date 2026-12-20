package org.a8043.cwaFX.annotations.bean;

import org.a8043.cwaFX.startup.StartupProgress;

import java.lang.annotation.*;

/**
 * Marks a method to be executed after the object is created and all dependencies are injected.
 * An initializer can be parameterless. A singleton {@link Bean} can also take one
 * {@link StartupProgress} parameter to report its current startup operation.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Initialize {
}
