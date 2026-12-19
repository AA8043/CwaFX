package org.a8043.cwaFX.annotations.settings;

import java.lang.annotation.*;

/**
 * Excludes a field or record component from automatic configuration mapping.
 * On an accessor, excludes that accessor from reading or writing configuration.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.METHOD, ElementType.RECORD_COMPONENT})
public @interface Ignore {
}
