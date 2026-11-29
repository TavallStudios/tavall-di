package org.tavall.dependency.access;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;
import org.junit.jupiter.api.Test;

class DependencyAccessSourceHeaderTest {

    @Test
    void exposesParsedHeaderValues() {
        Set<String> typeParams = Set.of("T", "R");
        DependencyAccessSourceHeader header = new DependencyAccessSourceHeader(
                "SomeClass", 42, 55, 66, 77, "MyClass", typeParams, "implements IFoo");

        assertEquals("MyClass", header.className());
        assertEquals(77, header.implementsClauseEndIndex());
    }
}
