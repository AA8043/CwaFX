package org.a8043.cwaFX.annotationProcessors;

import com.google.auto.service.AutoService;
import org.a8043.cwaFX.annotations.bean.Autowired;
import org.a8043.cwaFX.annotations.bean.Bean;
import org.a8043.cwaFX.annotations.bean.OnEventStream;
import org.a8043.cwaFX.userEvent.Event;
import org.a8043.cwaFX.userEvent.EventStream;

import javax.annotation.processing.*;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.MirroredTypeException;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Types;
import javax.tools.Diagnostic;
import java.util.Set;

@AutoService(Processor.class)
@SupportedAnnotationTypes("org.a8043.cwaFX.annotations.bean.OnEventStream")
@SupportedSourceVersion(SourceVersion.RELEASE_25)
public class OnEventStreamProcessor extends AbstractProcessor {
    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
        Types types = processingEnv.getTypeUtils();
        TypeMirror streamType = processingEnv.getElementUtils().getTypeElement(EventStream.class.getCanonicalName()).asType();
        TypeMirror baseEventType = processingEnv.getElementUtils().getTypeElement(Event.class.getCanonicalName()).asType();
        for (Element field : roundEnv.getElementsAnnotatedWith(OnEventStream.class)) {
            if (field.getEnclosingElement().getAnnotation(Bean.class) == null) {
                error(field, "@OnEventStream fields must be declared in a @Bean class");
            }
            if (field.getModifiers().contains(Modifier.STATIC) || field.getModifiers().contains(Modifier.FINAL)) {
                error(field, "@OnEventStream fields must be non-static and non-final");
            }
            if (field.getAnnotation(Autowired.class) != null) {
                error(field, "@OnEventStream fields cannot also use @Autowired");
            }
            if (!(field.asType() instanceof DeclaredType declared)
                || !types.isSameType(types.erasure(declared), types.erasure(streamType))
                || declared.getTypeArguments().size() != 1
                || !(declared.getTypeArguments().getFirst() instanceof DeclaredType eventArgument)
                || !types.isSameType(eventArgument, types.erasure(eventArgument))
                || !types.isSubtype(eventArgument, baseEventType)
                || !types.isAssignable(eventType(field.getAnnotation(OnEventStream.class)), eventArgument)) {
                error(field, "@OnEventStream fields must be EventStream parameterized with the specified event class or an event superclass");
            }
        }
        return true;
    }

    private static TypeMirror eventType(OnEventStream annotation) {
        try {
            annotation.value();
            throw new IllegalStateException("Expected an annotation type mirror");
        } catch (MirroredTypeException exception) {
            return exception.getTypeMirror();
        }
    }

    private void error(Element field, String message) {
        processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR, message, field);
    }
}
