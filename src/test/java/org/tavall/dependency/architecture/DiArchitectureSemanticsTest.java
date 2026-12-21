package org.tavall.dependency.architecture;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.tavall.dependency.DependencyLoader;
import org.tavall.dependency.composition.DependencyBundleFactory;

class DiArchitectureSemanticsTest {

    @Test
    void directMapAccessProhibitedOutsideDependencyInfrastructure() {
        assertFalse(DiArchitectureSemantics.isDirectMapAccessProhibited(DependencyLoader.class));
        assertFalse(DiArchitectureSemantics.isDirectMapAccessProhibited(DependencyBundleFactory.class));
        assertTrue(DiArchitectureSemantics.isDirectMapAccessProhibited(String.class));
        assertTrue(DiArchitectureSemantics.isDirectMapAccessProhibited(null));
    }
}
