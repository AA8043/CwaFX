package org.a8043.cwaFX.i18n;

import javafx.beans.binding.StringBinding;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tab;
import javafx.scene.control.Tooltip;
import javafx.scene.text.Text;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.a8043.cwaFX.components.MaterialSwitch;

import java.text.MessageFormat;
import java.util.*;

/**
 * Resolves localized messages from application and framework resource bundles.
 * Application keys override framework keys; bundles are initialized during JavaFX startup.
 * Before startup, framework messages are available in the JVM's default locale.
 */
@Slf4j
public class I18n {
    private record Bundles(ResourceBundle application, ResourceBundle framework) {}

    private static final ObjectProperty<Bundles> bundles =
        new SimpleObjectProperty<>(new Bundles(null, loadFrameworkBundle(Locale.getDefault())));

    /**
     * Combined application and framework bundle for FXML loaders; use after application startup.
     */
    @Getter
    private static final ResourceBundle bundle = new ResourceBundle() {
        @Override
        protected Object handleGetObject(String key) {
            Bundles current = bundles.get();
            return current.application() != null && current.application().containsKey(key)
                ? current.application().getObject(key) : current.framework().getObject(key);
        }

        @Override
        public Enumeration<String> getKeys() {
            Bundles current = bundles.get();
            Set<String> keys = new HashSet<>(current.framework().keySet());
            if (current.application() != null) keys.addAll(current.application().keySet());
            return Collections.enumeration(keys);
        }
    };

    /**
     * Loads the application and framework bundles for the selected locale and updates translation bindings.
     * Call on the JavaFX Application Thread when translations are bound to UI properties.
     */
    public static void load(Class<?> clazz, Locale locale) {
        log.info("Language: {}", locale.getDisplayName());
        bundles.set(new Bundles(loadAppBundle(locale, clazz.getClassLoader()), loadFrameworkBundle(locale)));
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

    /**
     * Creates a read-only translation property that updates when {@link #load(Class, Locale)} is called.
     * Formatting arguments are captured when the property is created.
     *
     * @param key the resource key
     * @param args values substituted into the message pattern
     * @return the observable formatted message
     */
    public static ReadOnlyStringProperty getProperty(String key, String... args) {
        Objects.requireNonNull(key, "key");
        String[] arguments = args == null ? null : args.clone();
        StringBinding translation = new StringBinding() {
            {
                bind(bundles);
            }

            @Override
            protected String computeValue() {
                return I18n.get(key, arguments);
            }
        };
        ReadOnlyStringWrapper property = new ReadOnlyStringWrapper();
        property.bind(translation);
        return property.getReadOnlyProperty();
    }

    /** Binds a labeled control's text to a translation, also usable as {@code I18n.i18nKey} in FXML. */
    public static void setI18nKey(Labeled target, String key) {
        target.textProperty().bind(getProperty(key));
    }

    /** Binds a text node's text to a translation. */
    public static void setI18nKey(Text target, String key) {
        target.textProperty().bind(getProperty(key));
    }

    /** Binds a menu item's text to a translation. */
    public static void setI18nKey(MenuItem target, String key) {
        target.textProperty().bind(getProperty(key));
    }

    /** Binds a tooltip's text to a translation. */
    public static void setI18nKey(Tooltip target, String key) {
        target.textProperty().bind(getProperty(key));
    }

    /** Binds a tab's text to a translation. */
    public static void setI18nKey(Tab target, String key) {
        target.textProperty().bind(getProperty(key));
    }

    /** Binds a MaterialSwitch's label text to a translation. */
    public static void setI18nKey(MaterialSwitch target, String key) {
        target.textProperty().bind(getProperty(key));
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
