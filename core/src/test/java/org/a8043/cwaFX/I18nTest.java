package org.a8043.cwaFX;

import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.Button;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tab;
import javafx.scene.control.Tooltip;
import javafx.scene.text.Text;
import org.a8043.cwaFX.components.MaterialSwitch;
import org.a8043.cwaFX.i18n.I18n;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class I18nTest {
    @Test
    void applicationBundleOverridesFrameworkBundleAndMissingKeysFallBack() {
        I18n.load(I18nTest.class, Locale.ENGLISH);
        try {
            assertEquals("Overridden submit", I18n.get("form.submit"));
            assertEquals("This field is required.", I18n.get("form.validation.required"));
            assertEquals("missing.key", I18n.get("missing.key"));

            I18n.load(I18nTest.class, Locale.SIMPLIFIED_CHINESE);
            assertEquals("此项为必填项。", I18n.get("form.validation.required"));
        } finally {
            I18n.load(I18nTest.class, Locale.ENGLISH);
        }
    }

    @Test
    void translationPropertyKeepsItsArgumentsAndUpdatesExistingBindings() {
        I18n.load(I18nTest.class, Locale.ENGLISH);
        try {
            String key = "form.validation.text-length.min";
            String[] arguments = {"5"};
            var message = I18n.getProperty(key, arguments);
            arguments[0] = "10";
            var overridden = I18n.getProperty("form.submit");
            var missing = I18n.getProperty("missing.key");

            var bound = new SimpleStringProperty();
            bound.bind(message);
            List<String> changes = new ArrayList<>();
            message.addListener((observable, oldValue, newValue) -> changes.add(newValue));

            assertEquals("Enter at least 5 characters.", bound.get());
            assertEquals("Overridden submit", overridden.get());
            assertEquals("missing.key", missing.get());

            I18n.load(I18nTest.class, Locale.SIMPLIFIED_CHINESE);
            assertEquals("请至少输入 5 个字符。", bound.get());
            assertEquals("Overridden submit", overridden.get());
            assertEquals("missing.key", missing.get());

            I18n.load(I18nTest.class, Locale.ENGLISH);
            assertEquals("Enter at least 5 characters.", bound.get());
            assertEquals(List.of("请至少输入 5 个字符。", "Enter at least 5 characters."), changes);
        } finally {
            I18n.load(I18nTest.class, Locale.ENGLISH);
        }
    }

    @Test
    void fxmlStaticKeysBindSupportedTextPropertiesAcrossLanguageChanges() throws Exception {
        CommandTestSupport.startToolkit();
        CommandTestSupport.onFx(() -> {
            I18n.load(I18nTest.class, Locale.ENGLISH);
            try {
                FXMLLoader loader = new FXMLLoader();
                loader.load(new ByteArrayInputStream("""
                    <?import javafx.scene.control.*?>
                    <?import javafx.scene.layout.VBox?>
                    <?import javafx.scene.text.Text?>
                    <?import org.a8043.cwaFX.components.MaterialSwitch?>
                    <?import org.a8043.cwaFX.i18n.I18n?>
                    <VBox xmlns:fx="http://javafx.com/fxml/1">
                        <Button fx:id="button" I18n.i18nKey="wizard.next">
                            <tooltip><Tooltip fx:id="tip" I18n.i18nKey="wizard.next" /></tooltip>
                        </Button>
                        <Text fx:id="text" I18n.i18nKey="wizard.next" />
                        <MaterialSwitch fx:id="toggle" I18n.i18nKey="wizard.next" />
                        <MenuBar>
                            <Menu>
                                <MenuItem fx:id="item" I18n.i18nKey="wizard.next" />
                            </Menu>
                        </MenuBar>
                        <TabPane><Tab fx:id="tab" I18n.i18nKey="wizard.next" /></TabPane>
                    </VBox>
                    """.getBytes(StandardCharsets.UTF_8)));

                var namespace = loader.getNamespace();
                Button button = (Button) namespace.get("button");
                List<StringProperty> textProperties = List.of(
                    button.textProperty(), ((Tooltip) namespace.get("tip")).textProperty(),
                    ((Text) namespace.get("text")).textProperty(), ((MaterialSwitch) namespace.get("toggle")).textProperty(),
                    ((MenuItem) namespace.get("item")).textProperty(), ((Tab) namespace.get("tab")).textProperty()
                );
                for (StringProperty text : textProperties) {
                    assertTrue(text.isBound());
                    assertEquals("Next", text.get());
                }

                I18n.load(I18nTest.class, Locale.SIMPLIFIED_CHINESE);
                for (StringProperty text : textProperties) {
                    assertEquals("下一步", text.get());
                }

                I18n.setI18nKey(button, "wizard.previous");
                assertEquals("上一步", button.getText());
                I18n.load(I18nTest.class, Locale.ENGLISH);
                assertEquals("Previous", button.getText());
                assertEquals("Next", ((Text) namespace.get("text")).getText());
            } finally {
                I18n.load(I18nTest.class, Locale.ENGLISH);
            }
            return null;
        });
    }
}
