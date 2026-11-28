package org.tavall.dependency.access;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DependencyAccessSourceLowererSimulationTest {

    @Test
    void resolvesRealTypeDeclarationsDespiteClassTextInCommentsAndLiterals() {
        String classSource = """
                package com.example;

                import org.tavall.dependency.DependencyAccess;
                import org.tavall.dependency.annotations.DelegatesTo;

                /**
                 * The repository's class index should not be treated as the type declaration.
                 */
                @DelegatesTo
                public final class Handler implements DependencyAccess<Repo, Service> {
                    // class Commented
                    /* class BlockCommented */
                    String literal = "class InString";
                    String textBlock = \"""
                            class InTextBlock
                            \""";
                }
                """;
        String recordSource = """
                package com.example;

                import org.tavall.dependency.DependencyAccess;
                import org.tavall.dependency.annotations.DelegatesTo;

                /**
                 * class index in record javadoc
                 */
                @DelegatesTo
                public record RecordHandler(Repo repo, Service service) implements DependencyAccess<Repo, Service> {
                    // class in comment
                    /* class in block comment */
                    String literal = "class InString";
                    String textBlock = \"""
                            class InTextBlock
                            \""";
                }
                """;
        String enumSource = """
                package com.example;

                import org.tavall.dependency.DependencyAccess;
                import org.tavall.dependency.annotations.DelegatesTo;

                /**
                 * class index in enum javadoc
                 */
                @DelegatesTo
                public enum EnumHandler implements DependencyAccess<Repo, Service> {
                    INSTANCE;
                    // class in comment
                    /* class in block comment */
                    static final String LITERAL = "class InString";
                    static final String TEXT_BLOCK = \"""
                            class InTextBlock
                            \""";
                }
                """;

        Map<String, String> loweredSources = new DependencyAccessSourceLowerer().lowerSources(
                Map.of(
                        "com.example.Handler", classSource,
                        "com.example.RecordHandler", recordSource,
                        "com.example.EnumHandler", enumSource
                )
        );

        assertTrue(loweredSources.containsKey("com.example.HandlerDependencyAccess"), "keys=" + loweredSources.keySet());
        assertTrue(loweredSources.containsKey("com.example.RecordHandlerDependencyAccess"), "keys=" + loweredSources.keySet());
        assertTrue(loweredSources.containsKey("com.example.EnumHandlerDependencyAccess"), "keys=" + loweredSources.keySet());

        assertTrue(loweredSources.get("com.example.HandlerDependencyAccess").contains("class HandlerDependencyAccess"));
        assertTrue(loweredSources.get("com.example.RecordHandlerDependencyAccess").contains("class RecordHandlerDependencyAccess"));
        assertTrue(loweredSources.get("com.example.EnumHandlerDependencyAccess").contains("class EnumHandlerDependencyAccess"));

        assertEquals(6, loweredSources.size());
    }
}
