package org.tavall.dependency.access;

import org.junit.jupiter.api.Test;
import org.tavall.dependency.DependencyAccess;
import org.tavall.dependency.GenerationOwnedDependencyAccess;
import org.tavall.dependency.maps.DependencyMap;

import java.lang.reflect.InvocationTargetException;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DependencyAccessSourceLowererTest {

    @Test
    void generatedNamedGettersUseTheInvocationViewAndRetireWithIt() throws Exception {
        var lowered = new DependencyAccessSourceLowerer().lowerSources(Map.of(
                "org.example.Command", """
                        package org.example;
                        import org.tavall.dependency.DependencyAccess;
                        import org.tavall.dependency.GenerationOwnedDependencyAccess;
                        import org.tavall.dependency.annotations.DelegatesTo;
                        @DelegatesTo(java.io.Serializable.class)
                        public final class Command extends GenerationOwnedDependencyAccess
                                implements java.io.Serializable, DependencyAccess<Request, Result, Runnable> {
                        }
                        """,
                "org.example.Request", "package org.example; public record Request(String value) {}",
                "org.example.Result", "package org.example; public record Result(String value) {}"));
        var generation = new DependencyMap();
        var owner = generation.registerInstance(Owner.class, new Owner());
        Runnable handler = new SharedHandler();
        generation.registerInstance(Runnable.class, handler);
        var output = DependencyAccessTestCompiler.compileSources(lowered);
        try (var loader = DependencyAccessTestCompiler.createClassLoader(output)) {
            var commandType = loader.loadClass("org.example.Command").asSubclass(GenerationOwnedDependencyAccess.class);
            var requestType = loader.loadClass("org.example.Request").asSubclass(Record.class);
            var resultType = loader.loadClass("org.example.Result").asSubclass(Record.class);
            var request = requestType.getConstructor(String.class).newInstance("repository");
            var result = resultType.getConstructor(String.class).newInstance("accepted");
            Object namedAccess;
            try (var invocation = owner.openInvocation(requestType, resultType)) {
                publish(invocation, requestType, request);
                var command = invocation.bind(GenerationOwnedDependencyAccess.class,
                        commandType.getConstructor().newInstance());
                namedAccess = ((DependencyAccess<?>) command).getInstance();
                assertSame(request, namedAccess.getClass().getMethod("request").invoke(namedAccess));
                var missing = assertThrows(InvocationTargetException.class,
                        () -> namedAccess.getClass().getMethod("result").invoke(namedAccess));
                assertInstanceOf(IllegalStateException.class, missing.getCause());
                publish(invocation, resultType, result);
                assertSame(result, namedAccess.getClass().getMethod("result").invoke(namedAccess));
                assertSame(handler, namedAccess.getClass().getMethod("runnable").invoke(namedAccess));
                assertSame(command, command.getDependencyMap().getInstance(java.io.Serializable.class));
            }
            var closed = assertThrows(InvocationTargetException.class,
                    () -> namedAccess.getClass().getMethod("request").invoke(namedAccess));
            assertInstanceOf(IllegalStateException.class, closed.getCause());
        } finally {
            generation.clear();
        }
    }

    private static <T> void publish(org.tavall.dependency.InvocationDependencyScope invocation,
                                    Class<T> type, Object value) {
        invocation.publish(type, type.cast(value));
    }

    private static final class Owner extends GenerationOwnedDependencyAccess { }

    private static final class SharedHandler implements Runnable {
        @Override
        public void run() { }
    }

    @Test
    void preservesSingleDependencyAccessWithoutGeneration() {
        Map<String, String> lowered = new DependencyAccessSourceLowerer()
                .lowerSources(sourcesFor("IRepository"));

        assertEquals(2, lowered.size());
        assertTrue(lowered.get("org.example.Handler")
                .contains("DependencyAccess<IRepository>"));
        assertFalse(lowered.containsKey("org.example.HandlerDependencyAccess"));
    }

    @Test
    void generatesTypedAccessForTwoToFourDependencies() {
        Map<String, String> lowered = new DependencyAccessSourceLowerer()
                .lowerSources(sourcesFor("IPlayerData", "IEconomyService", "RewardAuditLogger"));

        String handler = lowered.get("org.example.Handler");
        String generated = lowered.get("org.example.HandlerDependencyAccess");

        assertTrue(handler.contains("DependencyAccess<HandlerDependencyAccess>"));
        assertTrue(generated.contains("IPlayerData playerData()"));
        assertTrue(generated.contains("IEconomyService economyService()"));
        assertTrue(generated.contains("RewardAuditLogger rewardAuditLogger()"));
        assertTrue(generated.contains("getDependencyMap().getInstance(IPlayerData.class)"));

        int delegatesToIndex = generated.indexOf(
                "@org.tavall.dependency.annotations.DelegatesTo");
        int classDeclarationIndex = generated.indexOf(
                "public final class HandlerDependencyAccess");
        assertTrue(delegatesToIndex >= 0);
        assertTrue(classDeclarationIndex > delegatesToIndex);
    }

    @Test
    void recognizesArrayDelegatesToBeforeExpandedDependencyAccess() {
        Map<String, String> sources = sourcesFor("IRepository", "IRegistry");
        String handler = sources.get("org.example.Handler").replace(
                "@DelegatesTo\n",
                "@DelegatesTo({IRepository.class, IRegistry.class})\n");
        sources.put("org.example.Handler", handler);

        Map<String, String> lowered = new DependencyAccessSourceLowerer().lowerSources(sources);

        String loweredHandler = lowered.get("org.example.Handler");
        String generated = lowered.get("org.example.HandlerDependencyAccess");
        assertTrue(loweredHandler.contains("@DelegatesTo({IRepository.class, IRegistry.class})"));
        assertTrue(loweredHandler.contains("DependencyAccess<HandlerDependencyAccess>"));
        assertTrue(generated.contains("IRepository repository()"));
        assertTrue(generated.contains("IRegistry registry()"));
    }

    @Test
    void ignoresTypeDeclarationTextInCommentsAndAnnotationStrings() {
        Map<String, String> sources = sourcesFor("IRepository", "IRegistry");
        String handler = sources.get("org.example.Handler").replace(
                "@DelegatesTo\n",
                "@DelegatesTo({IRepository.class, IRegistry.class})\n"
                        + "@org.tavall.dependency.annotations.CompositionBoundary(\"interface Adapter; class Adapter\")\n"
                        + "/* interface CommentedAdapter; class CommentedAdapter */\n");
        sources.put("org.example.Handler", handler);

        Map<String, String> lowered = new DependencyAccessSourceLowerer().lowerSources(sources);

        String loweredHandler = lowered.get("org.example.Handler");
        String generated = lowered.get("org.example.HandlerDependencyAccess");
        assertTrue(loweredHandler.contains(
                "@org.tavall.dependency.annotations.CompositionBoundary(\"interface Adapter; class Adapter\")"));
        assertTrue(loweredHandler.contains("DependencyAccess<HandlerDependencyAccess>"));
        assertTrue(generated.contains("IRepository repository()"));
        assertTrue(generated.contains("IRegistry registry()"));
    }

    @Test
    void supportsMoreThanFourDependenciesWithoutAnArityLimit() {
        Map<String, String> lowered = new DependencyAccessSourceLowerer()
                .lowerSources(sourcesFor(
                        "IDependencyOne",
                        "IDependencyTwo",
                        "IDependencyThree",
                        "IDependencyFour",
                        "IDependencyFive",
                        "IDependencySix",
                        "IDependencySeven",
                        "IDependencyEight",
                        "IDependencyNine",
                        "IDependencyTen"));

        String generated = lowered.get("org.example.HandlerDependencyAccess");
        assertTrue(generated.contains("dependencyOne()"));
        assertTrue(generated.contains("dependencyTen()"));
    }

    @Test
    void lowersLeadingAcronymsToLowerCamelAccessors() {
        Map<String, String> lowered = new DependencyAccessSourceLowerer()
                .lowerSources(sourcesFor("FFAEntityTransaction", "ISecondDependency"));

        String generated = lowered.get("org.example.HandlerDependencyAccess");
        assertTrue(generated.contains("FFAEntityTransaction ffaEntityTransaction()"));
    }

    @Test
    void rejectsExpandedAccessWithoutDelegatesTo() {
        Map<String, String> sources = sourcesFor("IDependencyOne", "IDependencyTwo");
        sources.put("org.example.Handler", sources.get("org.example.Handler")
                .replace("@DelegatesTo\n", ""));

        IllegalArgumentException failure = assertThrows(
                IllegalArgumentException.class,
                () -> new DependencyAccessSourceLowerer().lowerSources(sources));

        assertTrue(failure.getMessage().contains("requires @DelegatesTo"));
    }

    @Test
    void providedFactoryUsesTheExistingExpandedTypedAccessGenerator() {
        Map<String, String> sources = sourcesFor("IConfiguration", "ISettings");
        sources.put("org.example.Handler", sources.get("org.example.Handler").replace("@DelegatesTo", "@org.tavall.dependency.annotations.ProvidedDependency({String.class})"));
        Map<String, String> lowered = new DependencyAccessSourceLowerer().lowerSources(sources);
        assertTrue(lowered.get("org.example.HandlerDependencyAccess").contains("IConfiguration configuration()"));
        assertTrue(lowered.get("org.example.HandlerDependencyAccess").contains("ISettings settings()"));
    }

    @Test
    void rejectsWildcardsTypeVariablesDuplicatesAndAccessorCollisions() {
        assertInvalid("? extends IDependencyOne", "IDependencyTwo", "wildcard");
        assertInvalid("Value", "IDependencyTwo", "type variable");
        assertInvalid("IDependencyOne", "IDependencyOne", "duplicate");
        assertInvalid("first.IPlayerData", "second.IPlayerData", "collision");
    }

    private void assertInvalid(String firstType, String secondType, String expectedMessage) {
        Map<String, String> sources = sourcesFor(firstType, secondType);
        sources.put("org.example.Handler", sources.get("org.example.Handler")
                .replace("public final class Handler", "public final class Handler<Value>"));

        IllegalArgumentException failure = assertThrows(
                IllegalArgumentException.class,
                () -> new DependencyAccessSourceLowerer().lowerSources(sources));

        assertTrue(failure.getMessage().contains(expectedMessage));
    }

    private Map<String, String> sourcesFor(String... dependencyTypes) {
        Map<String, String> sources = new LinkedHashMap<>();
        for (String dependencyType : dependencyTypes) {
            if (dependencyType.contains("?") || dependencyType.equals("Value")) {
                continue;
            }
            String simpleName = dependencyType.substring(dependencyType.lastIndexOf('.') + 1);
            String packageName = dependencyType.contains(".")
                    ? dependencyType.substring(0, dependencyType.lastIndexOf('.'))
                    : "org.example";
            sources.put(packageName + "." + simpleName, """
                    package %s;

                    public interface %s {
                    }
                    """.formatted(packageName, simpleName));
        }

        sources.put("org.example.Handler", """
                package org.example;

                import org.tavall.dependency.DependencyAccess;
                import org.tavall.dependency.annotations.DelegatesTo;

                @DelegatesTo
                public final class Handler
                        implements DependencyAccess<%s> {
                }
                """.formatted(String.join(", ", dependencyTypes)));
        return sources;
    }
}
