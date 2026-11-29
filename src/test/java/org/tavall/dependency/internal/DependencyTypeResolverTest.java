package org.tavall.dependency.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DependencyTypeResolverTest {

    interface Generic<T> {}
    static class StringGeneric implements Generic<String> {}

    @Test
    void resolveTypeParametersReturnsResolvedArguments() {
        DependencyTypeResult result = DependencyTypeResolver.resolveTypeParameters(
                StringGeneric.class, Generic.class);

        assertNotNull(result);
        assertTrue(result.hasTypeArgument(0));
        assertEquals(String.class, result.getTypeArgument(0));
        assertFalse(result.hasTypeArgument(1));
    }

    @Test
    void resolveTypeParametersReturnsEmptyForUnrelatedType() {
        DependencyTypeResult result = DependencyTypeResolver.resolveTypeParameters(
                String.class, Generic.class);

        assertNotNull(result);
        assertFalse(result.hasTypeArgument(0));
    }
}
