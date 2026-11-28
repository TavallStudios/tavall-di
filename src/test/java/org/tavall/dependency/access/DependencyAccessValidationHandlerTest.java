package org.tavall.dependency.access;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.annotation.Annotation;
import org.junit.jupiter.api.Test;
import org.tavall.dependency.annotations.GrantedDependencyAccess;

class DependencyAccessValidationHandlerTest {

    interface IAccess {}
    interface IDependency {}

    @GrantedDependencyAccess(accessType = IAccess.class, dependencyTypes = {IDependency.class})
    static class AnnotatedDependency {}

    @Test
    void isGrantedDependencyAccessRecognizesMatchingAnnotation() throws Exception {
        Annotation annotation = AnnotatedDependency.class.getAnnotations()[0];
        DependencyAccessValidationHandler handler = new DependencyAccessValidationHandler();

        assertTrue(handler.isGrantedDependencyAccess(annotation));
        assertFalse(handler.isGrantedDependencyAccess(null));
        assertFalse(handler.isGrantedDependencyAccess((Annotation) () -> Override.class));
    }
}
