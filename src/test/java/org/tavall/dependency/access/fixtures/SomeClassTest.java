package org.tavall.dependency.access.fixtures;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.tavall.dependency.DependencyAccess;
import org.tavall.dependency.annotations.DelegatesTo;
import org.tavall.dependency.maps.DependencyMap;

class SomeClassTest {

    @AfterEach
    void clearDependencyMap() {
        DependencyMap.getDependencyMap().clear();
    }

    @Test
    void declaresDelegatedAccessContract() {
        assertTrue(DependencyAccess.class.isAssignableFrom(SomeClass.class));
        assertTrue(ISomeClass.class.isAssignableFrom(SomeClass.class));

        DelegatesTo delegatesTo = SomeClass.class.getAnnotation(DelegatesTo.class);
        assertSame(1, delegatesTo.value().length);
        assertSame(ISomeClass.class, delegatesTo.value()[0]);
        assertSame(ISomeClass.class, SomeClass.class.getInterfaces()[0]);
    }

    @Test
    void lookupDelegatedInterfaceReturnsRegisteredInstance() {
        SomeClass<?> instance = new SomeClass<>();
        DependencyMap.getDependencyMap().registerInstance(ISomeClass.class, instance);

        assertSame(ISomeClass.class, instance.getDependencyAccessType());
        assertSame(instance, instance.lookupDelegatedInterface());
    }
}
