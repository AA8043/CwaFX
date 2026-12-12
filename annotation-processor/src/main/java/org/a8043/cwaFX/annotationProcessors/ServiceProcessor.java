package org.a8043.cwaFX.annotationProcessors;

import com.google.auto.service.AutoService;
import org.a8043.cwaFX.annotations.bean.Service;

import javax.annotation.processing.*;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.tools.Diagnostic;
import java.util.Set;

@AutoService(Processor.class)
@SupportedAnnotationTypes("org.a8043.cwaFX.annotations.bean.Service")
@SupportedSourceVersion(SourceVersion.RELEASE_25)
public class ServiceProcessor extends AbstractProcessor {
    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
        for (Element element : roundEnv.getElementsAnnotatedWith(Service.class)) {
            TypeElement type = (TypeElement) element;
            if (!type.getKind().isClass() || type.getModifiers().contains(Modifier.ABSTRACT)) {
                processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR,
                    "@Service must annotate a concrete class", type);
            }
            // ServiceHandler uses Class.getInterfaces(), which excludes inherited interfaces.
            if (type.getInterfaces().isEmpty()) {
                processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR,
                    "@Service class must directly implement at least one interface", type);
            }
        }
        return true;
    }
}
