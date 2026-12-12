package org.a8043.cwaFX.annotationProcessors;

import org.junit.jupiter.api.io.TempDir;

import javax.annotation.processing.Processor;
import javax.tools.*;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

abstract class ProcessorTestSupport {
    @TempDir
    Path directory;

    Compilation compile(String source, Processor... processors) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "Tests must run with a JDK");
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        JavaFileObject file = new SimpleJavaFileObject(URI.create("string:///TestCase.java"),
            JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return source;
            }
        };
        try (StandardJavaFileManager manager = compiler.getStandardFileManager(diagnostics, Locale.ROOT, null)) {
            List<String> options = List.of("--release", "25", "-proc:only", "-classpath",
                System.getProperty("processor.test.classpath"), "-d", directory.toString());
            JavaCompiler.CompilationTask task = compiler.getTask(null, manager, diagnostics, options,
                null, List.of(file));
            // An empty array deliberately uses service discovery to test processor registration.
            if (processors.length > 0) {
                task.setProcessors(Arrays.asList(processors));
            }
            return new Compilation(task.call(), List.copyOf(diagnostics.getDiagnostics()));
        }
    }

    record Compilation(boolean success, List<Diagnostic<? extends JavaFileObject>> diagnostics) {
        void assertSuccess() {
            assertTrue(success, diagnostics::toString);
        }

        void assertError(String message) {
            assertFalse(success, "Invalid annotation usage must fail compilation");
            assertTrue(diagnostics.stream().anyMatch(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.ERROR
                && diagnostic.getMessage(Locale.ROOT).contains(message)
                && diagnostic.getLineNumber() > 0), diagnostics::toString);
        }

        void assertWarning(String message) {
            assertSuccess();
            assertTrue(diagnostics.stream().anyMatch(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.WARNING
                && diagnostic.getMessage(Locale.ROOT).contains(message)
                && diagnostic.getLineNumber() > 0), diagnostics::toString);
        }
    }
}
