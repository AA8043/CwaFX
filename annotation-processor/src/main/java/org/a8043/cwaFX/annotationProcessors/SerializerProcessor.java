package org.a8043.cwaFX.annotationProcessors;

import com.google.auto.service.AutoService;
import org.a8043.cwaFX.annotations.settings.Serializer;

import javax.annotation.processing.*;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.tools.Diagnostic;
import java.util.Set;

@AutoService(Processor.class)
@SupportedAnnotationTypes("org.a8043.cwaFX.annotations.settings.Serializer")
@SupportedSourceVersion(SourceVersion.RELEASE_25)
public class SerializerProcessor extends AbstractProcessor {
    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
        TypeElement jsonObject = processingEnv.getElementUtils().getTypeElement("cn.hutool.json.JSONObject");
        for (Element element : roundEnv.getElementsAnnotatedWith(Serializer.class)) {
            ExecutableElement method = (ExecutableElement) element;
            if (!method.getParameters().isEmpty()) {
                error("@Serializer method must accept no parameters", method);
            }
            if (jsonObject != null && !processingEnv.getTypeUtils().isSameType(
                processingEnv.getTypeUtils().erasure(method.getReturnType()), jsonObject.asType())) {
                error("@Serializer method must return JSONObject", method);
            }
            long count = method.getEnclosingElement().getEnclosedElements().stream()
                .filter(member -> member.getAnnotation(Serializer.class) != null)
                .count();
            if (count > 1) {
                error("Only one @Serializer method is allowed per class", method);
            }
        }
        return true;
    }

    private void error(String message, Element element) {
        processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR, message, element);
    }
}
