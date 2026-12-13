package org.a8043.cwaFX.annotationProcessors;

import com.google.auto.service.AutoService;
import org.a8043.cwaFX.annotations.settings.Deserializer;
import org.a8043.cwaFX.annotations.settings.SettingsUpdate;

import javax.annotation.processing.*;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.tools.Diagnostic;
import java.util.Set;

@AutoService(Processor.class)
@SupportedAnnotationTypes("org.a8043.cwaFX.annotations.settings.Deserializer")
@SupportedSourceVersion(SourceVersion.RELEASE_25)
public class DeserializerProcessor extends AbstractProcessor {
    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
        TypeElement jsonObject = processingEnv.getElementUtils().getTypeElement("cn.hutool.json.JSONObject");
        TypeElement settingsUpdate = processingEnv.getElementUtils().getTypeElement(SettingsUpdate.class.getName());
        var types = processingEnv.getTypeUtils();
        for (Element element : roundEnv.getElementsAnnotatedWith(Deserializer.class)) {
            ExecutableElement method = (ExecutableElement) element;
            if (method.getParameters().size() != 1 || (jsonObject != null
                                                       && !types.isSameType(method.getParameters().getFirst().asType(), jsonObject.asType()))) {
                error("@Deserializer method must accept a single JSONObject parameter", method);
            }
            if (!method.getModifiers().contains(Modifier.STATIC)) {
                error("@Deserializer method must be static", method);
            }
            if (!(method.getReturnType() instanceof DeclaredType result)
                || !result.asElement().equals(settingsUpdate)
                || result.getTypeArguments().size() != 1
                || result.getTypeArguments().getFirst().getKind() != TypeKind.DECLARED
                || !types.isSameType(types.erasure(result.getTypeArguments().getFirst()),
                types.erasure(method.getEnclosingElement().asType()))) {
                error("@Deserializer method must return SettingsUpdate parameterized with the declaring class", method);
            }
            long count = method.getEnclosingElement().getEnclosedElements().stream()
                .filter(member -> member.getAnnotation(Deserializer.class) != null)
                .count();
            if (count > 1) {
                error("Only one @Deserializer method is allowed per class", method);
            }
        }
        return true;
    }

    private void error(String message, Element element) {
        processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR, message, element);
    }
}
