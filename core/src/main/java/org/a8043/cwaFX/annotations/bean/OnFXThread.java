package org.a8043.cwaFX.annotations.bean;

import java.lang.annotation.*;

/**
 * Marks a method to be executed on the JavaFX Application Thread.
 * Takes effect when the method is invoked through {@link org.a8043.cwaFX.Util#invokeMethod}.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface OnFXThread {
}
