package org.tavall.dependency.access;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.tavall.dependency.annotations.GrantedDependencyAccess;
import org.tavall.dependency.annotations.VariableTypeArguments;

class DependencyAccessGrantHandlerTest {

    @VariableTypeArguments
    interface IAccess {}

    interface IDependency {}

    @GrantedDependencyAccess(accessType = IAccess.class, dependencyTypes = {IDependency.class})
    static class AnnotatedDependency {}

    static class PlainDependency {}

    @Test
    void findGrantedDependencyAccessesReturnsDescriptorsForAnnotatedClass() {
        DependencyAccessGrantHandler handler = new DependencyAccessGrantHandler();

        List<DependencyAccessGrantDescriptor> descriptors =
                handler.findGrantedDependencyAccesses(AnnotatedDependency.class);

        assertEquals(1, descriptors.size());
        assertEquals(IAccess.class, descriptors.get(0).accessType());
        assertEquals(List.of(IDependency.class), descriptors.get(0).dependencyTypes());
    }

    @Test
    void findGrantedDependencyAccessesReturnsEmptyForUnannotatedClass() {
        DependencyAccessGrantHandler handler = new DependencyAccessGrantHandler();

        assertTrue(handler.findGrantedDependencyAccesses(PlainDependency.class).isEmpty());
        assertFalse(handler.hasGrantedDependencyAccess(PlainDependency.class));
        assertTrue(handler.hasGrantedDependencyAccess(AnnotatedDependency.class));
    }
}
