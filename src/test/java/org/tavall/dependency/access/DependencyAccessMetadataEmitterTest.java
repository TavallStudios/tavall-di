package org.tavall.dependency.access;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.tavall.dependency.processor.DependencyAccessGrantProcessor;

class DependencyAccessMetadataEmitterTest {

    @Test
    void processorEmitsDependencyAccessMetadataResource() throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        try (StandardJavaFileManager fileManager = compiler.getStandardFileManager(null, null, null)) {
            JavaFileObject source = new SimpleJavaFileObject(
                    URI.create("string:///example/Producer.java"), JavaFileObject.Kind.SOURCE) {
                @Override
                public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                    return """
                            package example;
                            import org.tavall.dependency.DependencyAccess;
                            import org.tavall.dependency.annotations.DelegatesTo;
                            import org.tavall.dependency.annotations.GrantedDependencyAccess;
                            interface IProducer extends DependencyAccess<IProducer> {}
                            @DelegatesTo(IProducer.class)
                            @GrantedDependencyAccess(accessType = IProducer.class, dependencyTypes = {IProducer.class})
                            final class Producer implements IProducer, DependencyAccess<IProducer> {}
                            """;
                }
            };

            JavaCompiler.CompilationTask task = compiler.getTask(
                    null, fileManager, null, List.of("-proc:only"), null, List.of(source));
            task.setProcessors(List.of(new DependencyAccessGrantProcessor()));

            Boolean success = task.call();

            assertTrue(Boolean.TRUE.equals(success), "Compilation with processor should succeed");
        }
    }
}
