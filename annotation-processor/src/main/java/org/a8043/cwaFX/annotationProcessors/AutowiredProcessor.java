package org.a8043.cwaFX.annotationProcessors;

import com.google.auto.service.AutoService;
import org.a8043.cwaFX.annotations.bean.Autowired;

import javax.annotation.processing.*;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.tools.Diagnostic;
import java.util.Set;

@AutoService(Processor.class)
@SupportedAnnotationTypes("org.a8043.cwaFX.annotations.bean.Autowired")
@SupportedSourceVersion(SourceVersion.RELEASE_25)
public class AutowiredProcessor extends AbstractProcessor {
    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
        for (Element field : roundEnv.getElementsAnnotatedWith(Autowired.class)) {
            // FieldAccessor enables reflective access: ordinary final instance fields,
            // static mutable fields and primitive fields are supported by Field.set.
            if (field.getModifiers().contains(Modifier.FINAL)
                && (field.getModifiers().contains(Modifier.STATIC)
                || field.getEnclosingElement().getKind() == ElementKind.RECORD)) {
                processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR,
                    "@Autowired cannot inject static final fields or record components", field);
            }
        }
        return true;
    }
}
