package org.a8043.cwaFX.annotationProcessors;

import com.google.auto.service.AutoService;
import org.a8043.cwaFX.annotations.Settings;
import org.a8043.cwaFX.annotations.bean.Bean;
import org.a8043.cwaFX.config.ConfigurationFile;

import javax.annotation.processing.*;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.tools.Diagnostic;
import java.util.Set;

@AutoService(Processor.class)
@SupportedAnnotationTypes("org.a8043.cwaFX.annotations.Settings")
@SupportedSourceVersion(SourceVersion.RELEASE_25)
public class SettingsProcessor extends AbstractProcessor {
    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
        for (Element element : roundEnv.getElementsAnnotatedWith(Settings.class)) {
            TypeElement type = (TypeElement) element;
            if ((type.getKind() != ElementKind.CLASS && type.getKind() != ElementKind.RECORD)
                || type.getModifiers().contains(Modifier.ABSTRACT)) {
                error("@Settings must annotate a concrete class", type);
            }
            Bean bean = type.getAnnotation(Bean.class);
            if (bean != null && !bean.single()) {
                error("@Settings class must not use @Bean(single = false)", type);
            }
            String path = type.getAnnotation(Settings.class).value();
            if (path.isBlank()) {
                error("@Settings file path must not be blank", type);
            } else {
                try {
                    ConfigurationFile.relativePath(path);
                } catch (IllegalArgumentException invalid) {
                    error("@Settings file path must name a file relative to settingsBaseDir", type);
                }
            }
        }
        return true;
    }

    private void error(String message, Element element) {
        processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR, message, element);
    }
}
