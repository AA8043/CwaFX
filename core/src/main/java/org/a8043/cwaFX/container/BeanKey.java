package org.a8043.cwaFX.container;

import cn.hutool.core.text.NamingCase;
import lombok.Value;

/**
 * Identifies a container registration by its declared type and camel-case name.
 * Equality uses both the type and the normalized, case-sensitive name.
 */
@Value
public class BeanKey {
    /**
     * Declared registration type, which may be an interface or superclass.
     */
    Class<?> clazz;
    /**
     * Bean name normalized with Hutool camel-case conversion.
     */
    String name;

    /**
     * Creates a registration key, normalizing the supplied name.
     *
     * @param clazz the registration type
     * @param name  the name to normalize
     */
    public BeanKey(Class<?> clazz, String name) {
        this.clazz = clazz;
        this.name = NamingCase.toCamelCase(name);
    }
}
