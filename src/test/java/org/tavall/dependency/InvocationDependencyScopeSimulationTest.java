package org.tavall.dependency;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.tavall.dependency.maps.DependencyMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.tavall.dependency.InvocationDependencyScopeTest.Adapter;
import org.tavall.dependency.InvocationDependencyScopeTest.Input;
import org.tavall.dependency.InvocationDependencyScopeTest.Owner;
import org.tavall.dependency.InvocationDependencyScopeTest.Result;

final class InvocationDependencyScopeSimulationTest {
    private final DependencyMap generation = new DependencyMap();
    private final Owner owner = generation.registerInstance(Owner.class, new Owner());

    @AfterEach
    void unloadGeneration() {
        generation.clear();
    }

    @Test
    void parallelAndNestedInvocationsReadOnlyTheirOwnValues() throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor();
             var outer = owner.openInvocation(Input.class)) {
            var outerAdapter = outer.bind(Adapter.class, new Adapter());
            outer.publish(Input.class, new Input("outer"));

            try (var nested = owner.openInvocation(Input.class)) {
                var nestedAdapter = nested.bind(Adapter.class, new Adapter());
                nested.publish(Input.class, new Input("nested"));
                assertEquals(new Input("nested"), nestedAdapter.getInstance());
                assertEquals(new Input("outer"), outerAdapter.getInstance());
            }

            var first = executor.submit(() -> executeAfterBothBind("first", barrier));
            var second = executor.submit(() -> executeAfterBothBind("second", barrier));
            assertEquals(new Result("first"), first.get(10, TimeUnit.SECONDS));
            assertEquals(new Result("second"), second.get(10, TimeUnit.SECONDS));
            assertEquals(new Input("outer"), outerAdapter.getInstance());
        }
    }

    private Result executeAfterBothBind(String name, CyclicBarrier barrier) throws Exception {
        try (var invocation = owner.openInvocation(Input.class, Result.class)) {
            var adapter = invocation.bind(Adapter.class, new Adapter());
            invocation.publish(Input.class, new Input(name));
            barrier.await(5, TimeUnit.SECONDS);
            invocation.publish(Result.class, new Result(adapter.getInstance().repository()));
            barrier.await(5, TimeUnit.SECONDS);
            return adapter.getDependencyMap().getInstance(Result.class);
        }
    }

    @Test
    void missingOrInvalidValuesNeverFallBackToTheParentOrDefaultConstruction() {
        assertThrows(IllegalStateException.class, () -> new Owner().openInvocation(Input.class));
        generation.registerInstance(Input.class, new Input("parent"));
        generation.registerInstance(Result.class, new Result("parent"));
        try (var invocation = owner.openInvocation(Input.class, Result.class, Constructible.class)) {
            var adapter = invocation.bind(Adapter.class, new Adapter());
            var lookup = adapter.getDependencyMap();

            assertThrows(IllegalStateException.class, adapter::getInstance);
            assertNull(lookup.findInstance(Result.class));
            assertThrows(IllegalStateException.class, () -> lookup.getInstance(Result.class));
            assertThrows(IllegalStateException.class, () -> lookup.getInstance(Constructible.class));
            assertThrows(IllegalArgumentException.class, () -> invocation.publish(Result.class, null));
            assertThrows(IllegalArgumentException.class, () -> invocation.publish(String.class, "unreserved"));
            invocation.publish(Input.class, new Input("invocation"));
            assertThrows(IllegalStateException.class, () -> invocation.publish(Input.class, new Input("duplicate")));
            assertEquals(new Input("invocation"), adapter.getInstance());
        }
        assertEquals(new Input("parent"), generation.getInstance(Input.class));
    }

    @Test
    void cancellationAndFailureCloseTheSameScopeBoundary() {
        var cancelled = owner.openInvocation(Input.class);
        var cancelledAdapter = cancelled.bind(Adapter.class, new Adapter());
        assertThrows(CancellationException.class, () -> {
            try (cancelled) {
                cancelled.publish(Input.class, new Input("cancelled"));
                throw new CancellationException();
            }
        });
        assertThrows(IllegalStateException.class, cancelledAdapter::getInstance);

        var failed = owner.openInvocation(Input.class);
        var failedAdapter = failed.bind(Adapter.class, new Adapter());
        assertThrows(IllegalArgumentException.class, () -> {
            try (failed) {
                failed.publish(Input.class, new Input("failed"));
                throw new IllegalArgumentException("command failed");
            }
        });
        assertThrows(IllegalStateException.class, failedAdapter::getInstance);
    }

    @Test
    void replacementAndUnloadRetireOpenInvocationsAndRetainedViews() {
        var invocation = owner.openInvocation(Input.class);
        var adapter = invocation.bind(Adapter.class, new Adapter());
        var retained = adapter.getDependencyMap();
        invocation.publish(Input.class, new Input("old"));
        var replacement = generation.replaceInstance(Owner.class, Owner::new);

        assertThrows(IllegalStateException.class, adapter::getInstance);
        assertThrows(IllegalStateException.class, () -> retained.findInstance(Input.class));
        assertThrows(IllegalStateException.class, () -> owner.openInvocation(Input.class));
        assertThrows(IllegalStateException.class, () -> invocation.bind(Adapter.class, new Adapter()));
        invocation.close();

        try (var next = replacement.openInvocation(Input.class)) {
            var nextAdapter = next.bind(Adapter.class, new Adapter());
            assertThrows(IllegalStateException.class, nextAdapter::getInstance);
            next.publish(Input.class, new Input("new"));
            assertEquals(new Input("new"), nextAdapter.getInstance());
            generation.clear();
            assertThrows(IllegalStateException.class, nextAdapter::getInstance);
            assertThrows(IllegalStateException.class, () -> next.publish(Input.class, new Input("late")));
        }
    }

    public static final class Constructible {
        public Constructible() {
            throw new AssertionError("Invocation values must be supplied");
        }
    }
}
