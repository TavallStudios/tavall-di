package org.tavall.dependency.access;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DependencyAccessSourceLowererMainTest {

    @TempDir
    Path tempDir;

    @Test
    void mainLowersSourceFileToOutputDirectory() throws Exception {
        Path sourceDir = tempDir.resolve("src");
        Path outputDir = tempDir.resolve("out");
        Files.createDirectories(sourceDir);

        String source = """
                package example;
                import org.tavall.dependency.annotations.DelegatesTo;
                import org.tavall.dependency.access.DependencyAccess;
                import org.tavall.dependency.maps.DependencyMap;
                @DelegatesTo(IProducer.class)
                public final class Producer implements IProducer, DependencyAccess<IProducer> {
                    public IProducer lookupDelegatedInterface() { return DependencyMap.getDependencyMap().resolve(IProducer.class); }
                    public Class<IProducer> getDependencyAccessType() { return IProducer.class; }
                    public String produce() { return "x"; }
                }
                """;
        Files.writeString(sourceDir.resolve("Producer.java"), source);

        DependencyAccessSourceLowererMain.main(new String[]{
                "--output", outputDir.toString(),
                "--source", sourceDir.toString()
        });

        assertTrue(Files.exists(outputDir.resolve("example/Producer.java")));
    }
}
