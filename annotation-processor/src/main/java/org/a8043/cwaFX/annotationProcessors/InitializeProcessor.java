package org.a8043.cwaFX.annotationProcessors;

import com.google.auto.service.AutoService;
import org.a8043.cwaFX.annotations.bean.Bean;
import org.a8043.cwaFX.annotations.bean.Initialize;
import org.a8043.cwaFX.startup.StartupProgress;

import javax.annotation.processing.*;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeMirror;
import javax.tools.Diagnostic;
import java.util.Set;

@AutoService(Processor.class)
@SupportedAnnotationTypes("org.a8043.cwaFX.annotations.bean.Initialize")
@SupportedSourceVersion(SourceVersion.RELEASE_25)
public class InitializeProcessor extends AbstractProcessor {
    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
        TypeMirror progress = processingEnv.getElementUtils().getTypeElement(StartupProgress.class.getName()).asType();
        for (Element element : roundEnv.getElementsAnnotatedWith(Initialize.class)) {
            ExecutableElement method = (ExecutableElement) element;
            var parameters = method.getParameters();
            if (parameters.isEmpty()) continue;
            Bean bean = method.getEnclosingElement().getAnnotation(Bean.class);
            if (bean == null || !bean.single() || parameters.size() != 1
                || !processingEnv.getTypeUtils().isSameType(parameters.getFirst().asType(), progress)) {
                processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR,
                    "@Initialize method must accept no parameters or a single StartupProgress parameter on a singleton @Bean",
                    method);
            }
        }
        return true;
    }
}
