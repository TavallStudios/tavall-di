package org.tavall.dependency.composition;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class DependencyBundleFactoryTest {

    static final class NotARecord implements IDependencyBundle {}

    @Test
    void getDependencyBundleFactoryReturnsInstance() {
        assertNotNull(DependencyBundleFactory.getDependencyBundleFactory());
    }

    @Test
    void createDependenciesRejectsNonRecordBundleType() {
        DependencyBundleFactory factory = DependencyBundleFactory.getDependencyBundleFactory();

        assertThrows(IllegalStateException.class,
                () -> factory.createDependencies(NotARecord.class));
    }

    @Test
    void createDependenciesRejectsNullBundleType() {
        DependencyBundleFactory factory = DependencyBundleFactory.getDependencyBundleFactory();

        assertThrows(IllegalArgumentException.class,
                () -> factory.createDependencies(null));
    }
}
