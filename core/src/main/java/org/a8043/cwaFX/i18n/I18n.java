package org.a8043.cwaFX.i18n;

import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.text.MessageFormat;
import java.util.*;

/**
 * Resolves localized messages from application and framework resource bundles.
 * Application keys override framework keys; bundles are initialized during JavaFX startup.
 * Before startup, framework messages are available in the JVM's default locale.
 */
@Slf4j
public class I18n {
    private static ResourceBundle appBundle;
    private static ResourceBundle frameworkBundle = loadFrameworkBundle(Locale.getDefault());
    /**
     * Combined application and framework bundle for FXML loaders; use after application startup.
     */
    @Getter
    private static final ResourceBundle bundle = new ResourceBundle() {
        @Override
        protected Object handleGetObject(String key) {
            return appBundle != null && appBundle.containsKey(key)
                ? appBundle.getObject(key) : frameworkBundle.getObject(key);
        }

        @Override
        public Enumeration<String> getKeys() {
            Set<String> keys = new HashSet<>(frameworkBundle.keySet());
            if (appBundle != null) keys.addAll(appBundle.keySet());
            return Collections.enumeration(keys);
        }
    };

    /**
     * Initializes bundles for the application class loader and selected locale.
     */
    public static void load(Class<?> clazz, Locale locale) {
        log.info("Language: {}", locale.getDisplayName());
        appBundle = loadAppBundle(locale, clazz.getClassLoader());
        frameworkBundle = loadFrameworkBundle(locale);
    }

    /**
     * Resolves a message and formats it using {@link MessageFormat}.
     * A missing key is logged and used as the message pattern itself.
     *
     * @param key  the resource key
     * @param args values substituted into the message pattern
     * @return the formatted message
     */
    public static String get(String key, String... args) {
        String str;
        try {
            str = bundle.getString(key);
        } catch (MissingResourceException e) {
            log.warn("Missing i18n key: {}", key);
            str = key;
        }
        return MessageFormat.format(str, (Object[]) args);
    }

    private static ResourceBundle loadAppBundle(Locale locale, ClassLoader classLoader) {
        try {
            return ResourceBundle.getBundle("languages.messages", locale, classLoader,
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_DEFAULT));
        } catch (MissingResourceException e) {
            if (locale == Locale.ENGLISH) {
                log.error("Failed to load app bundle for locale: {}", locale);
                return new ResourceBundle() {
                    @Override
                    protected Object handleGetObject(String key) {
                        return null;
                    }

                    @Override
                    public Enumeration<String> getKeys() {
                        return Collections.enumeration(new HashSet<>());
                    }
                };
            }
            return loadAppBundle(Locale.ENGLISH, classLoader);
        }
    }

    private static ResourceBundle loadFrameworkBundle(Locale locale) {
        try {
            return ResourceBundle.getBundle("defaultLanguages.messages", locale, I18n.class.getClassLoader(),
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_DEFAULT));
        } catch (MissingResourceException e) {
            log.error("Failed to load framework bundle for locale: {}", locale);
            return loadFrameworkBundle(Locale.ENGLISH);
        }
    }
}
