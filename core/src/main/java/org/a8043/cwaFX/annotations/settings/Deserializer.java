package org.a8043.cwaFX.annotations.settings;

import cn.hutool.json.JSONObject;
import org.a8043.cwaFX.config.SettingsUpdate;

import java.lang.annotation.*;

/**
 * Marks a method as a deserializer for a settings class.
 * The annotated method must be static, accept a {@link JSONObject}, and return a
 * {@link SettingsUpdate} parameterized with the declaring class. Parse and validate
 * independent settings data in the method before returning the update.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Deserializer {
}
