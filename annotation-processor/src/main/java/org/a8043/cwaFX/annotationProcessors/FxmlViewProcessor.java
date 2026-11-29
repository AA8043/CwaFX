package org.a8043.cwaFX.annotationProcessors;

import com.google.auto.service.AutoService;
import org.a8043.cwaFX.annotations.view.FxmlView;

import javax.annotation.processing.*;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.TypeElement;
import javax.tools.Diagnostic;
import java.util.Set;

@AutoService(Processor.class)
@SupportedAnnotationTypes("org.a8043.cwaFX.annotations.view.FxmlView")
@SupportedSourceVersion(SourceVersion.RELEASE_21)
public class FxmlViewProcessor extends AbstractProcessor {
    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
        for (Element type : roundEnv.getElementsAnnotatedWith(FxmlView.class)) {
            String name = type.getAnnotation(FxmlView.class).value();
            // Empty uses FxmlViewHandler's generated name; explicit names go to PageRegistry.
            if (!name.isEmpty() && name.isBlank()) {
                processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR,
                    "@FxmlView explicit view name must not be blank; use an empty name for automatic naming", type);
            }
        }
        return true;
    }
}
