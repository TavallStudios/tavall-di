package org.tavall.dependency;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.tavall.dependency.annotations.DelegatesTo;
import org.tavall.dependency.maps.DependencyMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class InvocationDependencyScopeTest {
    private final DependencyMap generation = new DependencyMap();

    @AfterEach
    void unloadGeneration() {
        generation.clear();
    }

    @Test
    void bindsParserInputAndPublishesResultThroughTheInvocationLifecycle() {
        Owner owner = generation.registerInstance(Owner.class, new Owner());
        Handler handler = generation.registerInstance(Handler.class, new Handler());
        Input input = new Input("tavall-di");
        Adapter adapter;

        try (var invocation = owner.openInvocation(Input.class, Result.class)) {
            invocation.publish(Input.class, input);
            adapter = invocation.bind(Adapter.class, new Adapter());
            assertSame(adapter, adapter.getDependencyMap().getInstance(Command.class));
            assertSame(input, adapter.getInstance());
            assertSame(handler, adapter.getDependencyMap().getInstance(Handler.class));
            Result result = handler.execute(adapter.getInstance());
            invocation.publish(Result.class, result);
            assertEquals(result, adapter.getDependencyMap().getInstance(Result.class));
        }

        assertThrows(IllegalStateException.class, adapter::getInstance);
        assertNull(generation.findInstance(Input.class));
        assertNull(generation.findInstance(Result.class));
        assertSame(handler, generation.getInstance(Handler.class));
    }

    record Input(String repository) { }
    record Result(String repository) { }

    static final class Owner extends GenerationOwnedDependencyAccess { }

    static final class Handler {
        Result execute(Input input) {
            return new Result(input.repository());
        }
    }

    interface Command { }

    @DelegatesTo(Command.class)
    static final class Adapter extends GenerationOwnedDependencyAccess
            implements Command, DependencyAccess<Input> { }
}
