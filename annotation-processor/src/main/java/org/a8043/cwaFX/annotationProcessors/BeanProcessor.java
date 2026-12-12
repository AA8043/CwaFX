package org.a8043.cwaFX.annotationProcessors;

import com.google.auto.service.AutoService;
import org.a8043.cwaFX.annotations.bean.Bean;

import javax.annotation.processing.*;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.tools.Diagnostic;
import java.util.Set;

@AutoService(Processor.class)
@SupportedAnnotationTypes("org.a8043.cwaFX.annotations.bean.Bean")
@SupportedSourceVersion(SourceVersion.RELEASE_25)
public class BeanProcessor extends AbstractProcessor {
    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
        for (Element element : roundEnv.getElementsAnnotatedWith(Bean.class)) {
            TypeElement type = (TypeElement) element;
            if (!type.getKind().isClass() || type.getModifiers().contains(Modifier.ABSTRACT)) {
                processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR,
                    "@Bean must annotate a concrete class", type);
            }
        }
        return true;
    }
}
