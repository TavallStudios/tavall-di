package org.tavall.dependency.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Test;

class DependencyTypeResultTest {

    @Test
    void exposesSourceTargetAndTypeArguments() {
        DependencyTypeResult result = new DependencyTypeResult(
                String.class,
                Number.class,
                new Class<?>[]{Integer.class, Long.class});

        assertEquals(String.class, result.getSourceType());
        assertEquals(Number.class, result.getTargetGenericType());
        assertEquals(Integer.class, result.getTypeArgument(0));
        assertEquals(Long.class, result.getTypeArgument(1));
        assertTrue(result.hasTypeArgument(0));
        assertFalse(result.hasTypeArgument(2));
        assertNull(result.getTypeArgument(-1));
        assertNull(result.getTypeArgument(2));
    }

    @Test
    void handlesMissingTypeArguments() {
        DependencyTypeResult result = new DependencyTypeResult(
                String.class,
                Number.class,
                new Class<?>[0]);

        assertFalse(result.hasTypeArgument(0));
        assertNull(result.getTypeArgument(0));
    }
}
