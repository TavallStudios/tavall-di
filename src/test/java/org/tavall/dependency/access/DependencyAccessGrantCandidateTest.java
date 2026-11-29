package org.tavall.dependency.access;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class DependencyAccessGrantCandidateTest {

    @Test
    void constructorCopiesDependencyTypesAndDefaultsNullToEmpty() {
        List<String> dependencyTypes = new ArrayList<>();
        dependencyTypes.add("org.example.IDependency");

        DependencyAccessGrantCandidate candidate =
                new DependencyAccessGrantCandidate("org.example.IAccess", dependencyTypes);
        dependencyTypes.add("org.example.IOther");

        assertEquals("org.example.IAccess", candidate.accessType());
        assertEquals(List.of("org.example.IDependency"), candidate.dependencyTypes());
    }

    @Test
    void constructorDefaultsNullDependencyTypesToEmptyList() {
        DependencyAccessGrantCandidate candidate =
                new DependencyAccessGrantCandidate("org.example.IAccess", null);

        assertTrue(candidate.dependencyTypes().isEmpty());
    }
}
