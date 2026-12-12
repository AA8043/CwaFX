package org.a8043.cwaFX.annotationProcessors;

import com.google.auto.service.AutoService;
import org.a8043.cwaFX.annotations.bean.*;
import org.a8043.cwaFX.annotations.settings.Deserializer;
import org.a8043.cwaFX.annotations.settings.Serializer;

import javax.annotation.processing.*;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.TypeElement;
import javax.tools.Diagnostic;
import java.util.Set;

@AutoService(Processor.class)
@SupportedAnnotationTypes("org.a8043.cwaFX.annotations.bean.OnFXThread")
@SupportedSourceVersion(SourceVersion.RELEASE_25)
public class OnFXThreadProcessor extends AbstractProcessor {
    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
        for (Element method : roundEnv.getElementsAnnotatedWith(OnFXThread.class)) {
            if (method.getAnnotation(Initialize.class) == null
                && method.getAnnotation(PreDestroy.class) == null
                && method.getAnnotation(OnEvent.class) == null
                && method.getAnnotation(OnKeyPressed.class) == null
                && (method.getAnnotation(Serializer.class) != null
                || method.getAnnotation(Deserializer.class) != null)) {
                processingEnv.getMessager().printMessage(Diagnostic.Kind.WARNING,
                    "@OnFXThread does not switch threads when invoked by SettingsHandler;"
                        + " it only takes effect through Util.invokeMethod", method);
            }
        }
        return true;
    }
}
