package org.tavall.dependency.access;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.tavall.dependency.annotations.GrantedDependencyAccess;
import org.tavall.dependency.annotations.VariableTypeArguments;

class DependencyTypeExpansionHandlerTest {

    @VariableTypeArguments
    interface IAccess {}
    interface IDependencyA {}
    interface IDependencyB {}

    @GrantedDependencyAccess(accessType = IAccess.class, dependencyTypes = {IDependencyA.class, IDependencyB.class})
    static class AnnotatedDependency {}

    @Test
    void expandGrantedDependencyAccessesResolvesAnnotationValues() {
        DependencyTypeExpansionHandler handler = new DependencyTypeExpansionHandler();
        GrantedDependencyAccess[] grants = AnnotatedDependency.class.getAnnotationsByType(GrantedDependencyAccess.class);

        List<DependencyAccessGrantDescriptor> descriptors = handler.expandGrantedDependencyAccesses(grants);

        assertEquals(1, descriptors.size());
        assertSame(IAccess.class, descriptors.get(0).accessType());
        assertEquals(List.of(IDependencyA.class, IDependencyB.class), descriptors.get(0).dependencyTypes());
    }

    @Test
    void expandGrantedDependencyAccessesReturnsEmptyForNoGrants() {
        DependencyTypeExpansionHandler handler = new DependencyTypeExpansionHandler();

        assertEquals(List.of(), handler.expandGrantedDependencyAccesses(new GrantedDependencyAccess[0]));
    }
}
