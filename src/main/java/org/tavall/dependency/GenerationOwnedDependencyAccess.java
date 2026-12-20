package org.tavall.dependency;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import org.tavall.dependency.maps.interfaces.IDependencyMap;

/**
 * Framework-owned binding to one dependency reload epoch; ordinary consumers only declare typed access.
 * <p>
 * <b>Architectural Role:</b> Canonical DI infrastructure base for managed epoch-owned
 * dependency consumers. Binds an instance to its owning {@link IDependencyMap} epoch prior to
 * dependency initialization, and fences retained references when the epoch is unbound.
 * <p>
 * <b>Reload-epoch fence:</b> The bound epoch is a subordinate reload fence only; it is never an
 * artifact or release identity. Artifact identity is the immutable version and digest of the
 * built bytes. The class name is retained in Stage A for subclass and {@code instanceof}
 * compatibility; new code uses the {@code *Epoch*} methods.
 * <p>
 * <b>Lifecycle &amp; Invariants:</b> An instance belongs to at most one live epoch. A retired
 * instance cannot be rebound or resurrected by subsequent registration calls. A replacement
 * epoch requires a fresh managed instance. When unbound through map replacement, removal,
 * or clearing, retained handles fail closed.
 * <p>
 * <b>Concurrency:</b> Fully thread-safe. Epoch binding transitions are guarded by an internal
 * monitor {@code bindingLock}, preventing rebind races across worker threads without exposing
 * locking monitors to consumers.
 */
public abstract class GenerationOwnedDependencyAccess implements IDependencyAccess {
    private volatile IDependencyMap owner;
    private volatile boolean retired;
    private final Object bindingLock = new Object();

    private final Set<InvocationDependencyScope> invocations = new HashSet<>();

    /**
     * Opens a scope for one invocation, reserving the given value tokens even before publication.
     * The caller closes the scope at the invocation boundary. Unbinding this owner also closes it.
     */
    public final InvocationDependencyScope openInvocation(Class<?>... valueTypes) {
        synchronized (bindingLock) {
            InvocationDependencyScope scope = new InvocationDependencyScope(this, getDependencyMap(), valueTypes);
            invocations.add(scope);
            return scope;
        }
    }

    final void forgetInvocation(InvocationDependencyScope scope) {
        synchronized (bindingLock) {
            invocations.remove(scope);
        }
    }

    /**
     * Binds this instance to an authoritative dependency epoch map.
     * <p>
     * <b>Invariants:</b> DI infrastructure binds before dependency initialization. An instance
     * cannot belong to two live epochs, cannot rebind to the same epoch as a replacement,
     * and cannot be rebound once retired.
     *
     * @param dependencyMap the owning dependency map epoch, non-null
     * @throws NullPointerException if {@code dependencyMap} is null
     * @throws IllegalStateException if this instance is retired, or is already bound to an epoch
     */
    public final void bindDependencyEpoch(IDependencyMap dependencyMap) {
        synchronized (bindingLock) {
            Objects.requireNonNull(dependencyMap, "dependencyMap");
            if (retired) {
                throw new IllegalStateException("Retired dependency generation cannot be rebound");
            }
            if (owner != null) {
                throw new IllegalStateException(owner == dependencyMap
                        ? "Dependency is already bound to this generation; replacement requires a fresh instance"
                        : "Dependency already belongs to another generation");
            }
            owner = dependencyMap;
        }
    }

    /**
     * @deprecated use {@link #bindDependencyEpoch(IDependencyMap)} instead; retained for Stage A compatibility
     */
    @Deprecated
    public final void bindDependencyGeneration(IDependencyMap dependencyMap) {
        bindDependencyEpoch(dependencyMap);
    }

    /**
     * Detaches this instance from its owning dependency epoch.
     * <p>
     * <b>Invariants:</b> Only the current owning epoch map may unbind the instance. Borrowed
     * references from other maps (such as parent references) are ignored without mutating binding
     * state. Once successfully unbound, the instance is permanently retired and retained references
     * fail closed.
     *
     * @param dependencyMap the dependency map attempting to unbind this instance
     */
    public final void unbindDependencyEpoch(IDependencyMap dependencyMap) {
        Set<InvocationDependencyScope> closing;
        synchronized (bindingLock) {
            if (owner != dependencyMap) return;
            owner = null;
            retired = true;
            closing = Set.copyOf(invocations);
            invocations.clear();
        }
        RuntimeException failure = null;
        for (InvocationDependencyScope scope : closing) {
            try {
                scope.close();
            } catch (RuntimeException cleanup) {
                if (failure == null) failure = cleanup;
                else failure.addSuppressed(cleanup);
            }
        }
        try {
            onDependencyEpochUnbound();
        } catch (RuntimeException cleanup) {
            if (failure == null) failure = cleanup;
            else failure.addSuppressed(cleanup);
        }
        if (failure != null) throw failure;
    }

    /**
     * @deprecated use {@link #unbindDependencyEpoch(IDependencyMap)} instead; retained for Stage A compatibility
     */
    @Deprecated
    public final void unbindDependencyGeneration(IDependencyMap dependencyMap) {
        unbindDependencyEpoch(dependencyMap);
    }

    /** Infrastructure verifies parent references before permitting mutation through an alias. */
    public final boolean isDependencyEpochOwnedBy(IDependencyMap dependencyMap) {
        return owner == dependencyMap;
    }

    /**
     * @deprecated use {@link #isDependencyEpochOwnedBy(IDependencyMap)} instead; retained for Stage A compatibility
     */
    @Deprecated
    public final boolean isDependencyGenerationOwnedBy(IDependencyMap dependencyMap) {
        return isDependencyEpochOwnedBy(dependencyMap);
    }

    /**
     * Checks if this instance has been permanently retired from dependency epochs.
     *
     * @return true if this instance was unbound and retired, false otherwise
     */
    public final boolean isDependencyEpochRetired() {
        return retired;
    }

    /**
     * @deprecated use {@link #isDependencyEpochRetired()} instead; retained for Stage A compatibility
     */
    @Deprecated
    public final boolean isDependencyGenerationRetired() {
        return isDependencyEpochRetired();
    }

    @Override
    public final IDependencyMap getDependencyMap() {
        IDependencyMap current = owner;
        if (current == null) {
            throw new IllegalStateException("Dependency generation is not bound or has been unloaded");
        }
        return current;
    }

    protected final void requireDependencyEpochBound() {
        getDependencyMap();
    }

    /**
     * @deprecated use {@link #requireDependencyEpochBound()} instead; retained for Stage A compatibility
     */
    @Deprecated
    protected final void requireDependencyGenerationBound() {
        requireDependencyEpochBound();
    }

    /** Nonblocking state invalidation only; teardown belongs to the runtime and must precede map removal.
     * This hook must not perform dependency lookup or mutate a replacement.
     * <p>
     * The default implementation invokes the legacy {@link #onDependencyGenerationUnbound()} hook so
     * existing subclasses overriding the old hook still run. New subclasses override this hook instead.
     */
    protected void onDependencyEpochUnbound() {
        onDependencyGenerationUnbound();
    }

    /**
     * Legacy unbound hook retained for Stage A subclass compatibility.
     * <p>
     * New subclasses override {@link #onDependencyEpochUnbound()} instead. The default
     * {@link #onDependencyEpochUnbound()} implementation delegates here, so subclasses
     * overriding only this hook continue to run when an epoch is unbound.
     *
     * @deprecated override {@link #onDependencyEpochUnbound()} instead; retained for Stage A compatibility
     */
    @Deprecated
    protected void onDependencyGenerationUnbound() { }
}
