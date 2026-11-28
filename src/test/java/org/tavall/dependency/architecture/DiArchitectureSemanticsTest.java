package org.tavall.dependency.architecture;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.tavall.dependency.DependencyLoader;
import org.tavall.dependency.composition.DependencyBundleFactory;

class DiArchitectureSemanticsTest {

    @Test
    void compositionBoundaryRecognizesApprovedTypes() {
        assertTrue(DiArchitectureSemantics.isApprovedCompositionBoundary(DependencyLoader.class));
        assertTrue(DiArchitectureSemantics.isApprovedCompositionBoundary(DependencyBundleFactory.class));
        assertFalse(DiArchitectureSemantics.isApprovedCompositionBoundary(String.class));
        assertFalse(DiArchitectureSemantics.isApprovedCompositionBoundary(null));
    }

    @Test
    void directMapAccessProhibitedOutsideCompositionBoundary() {
        assertFalse(DiArchitectureSemantics.isDirectMapAccessProhibited(DependencyLoader.class));
        assertTrue(DiArchitectureSemantics.isDirectMapAccessProhibited(String.class));
        assertTrue(DiArchitectureSemantics.isDirectMapAccessProhibited(null));
    }
}
