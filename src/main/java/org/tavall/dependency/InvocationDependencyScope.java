package org.tavall.dependency;

import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import org.tavall.dependency.access.DependencyAccessSourceLowerer;
import org.tavall.dependency.annotations.CompositionBoundary;
import org.tavall.dependency.annotations.DelegatesTo;
import org.tavall.dependency.maps.DependencyMap;
import org.tavall.dependency.maps.interfaces.IDependencyMap;
import org.tavall.dependency.metadata.interfaces.IDependencyMetaData;

/** One invocation's supplied values and typed adapters, owned by a live DI generation. */
@CompositionBoundary("Invocation adapter and value binding")
public final class InvocationDependencyScope implements AutoCloseable {
    private GenerationOwnedDependencyAccess owner;
    private final Set<Class<?>> valueTypes;
    private final AccessMap access = new AccessMap();
    private final DependencyMap local = new DependencyMap() {
        @Override
        protected IDependencyMap dependencyAccessMap() {
            return access;
        }
    };
    private volatile IDependencyMap parent;

    InvocationDependencyScope(GenerationOwnedDependencyAccess owner, IDependencyMap parent,
                              Class<?>[] valueTypes) {
        if (parent instanceof AccessMap) {
            throw new IllegalStateException("Open nested invocations from the generation owner");
        }
        this.owner = owner;
        this.parent = parent;
        this.valueTypes = Set.of(valueTypes);
        if (this.valueTypes.stream().anyMatch(IDependencyAccess.class::isAssignableFrom)) {
            throw new IllegalArgumentException("Invocation value tokens cannot be dependency access types");
        }
    }

    /** Publishes one non-null parser input or result for a reserved token. */
    public <T> T publish(Class<T> type, T value) {
        return whileOpen(ignored -> {
            if (!valueTypes.contains(type) || value instanceof IDependencyAccess) {
                throw new IllegalArgumentException("Expected an invocation value for a reserved token");
            }
            if (local.isInstanceRegistered(type)) {
                throw new IllegalStateException("Invocation value already published: " + type.getName());
            }
            return local.registerInstance(type, value);
        });
    }

    /** Binds a fresh invocation adapter and its declared aliases through the DI lifecycle. */
    public <T extends GenerationOwnedDependencyAccess> T bind(Class<T> type, T adapter) {
        return whileOpen(ignored -> {
            Objects.requireNonNull(adapter, "adapter");
            DelegatesTo aliases = adapter.getClass().getAnnotation(DelegatesTo.class);
            if (valueTypes.contains(type) || (aliases != null
                    && Set.of(aliases.value()).stream().anyMatch(valueTypes::contains))) {
                throw new IllegalArgumentException("Invocation adapter cannot occupy a value token");
            }
            return local.registerInstance(type, adapter);
        });
    }

    private <T> T whileOpen(Function<IDependencyMap, T> action) {
        IDependencyMap current = parent;
        if (current == null) {
            throw new IllegalStateException("Invocation dependency scope is closed");
        }
        synchronized (current) {
            if (parent != current || !owner.isDependencyGenerationOwnedBy(current)) {
                throw new IllegalStateException("Invocation dependency scope is closed");
            }
            T result = action.apply(current);
            if (parent != current || !owner.isDependencyGenerationOwnedBy(current)) {
                throw new IllegalStateException("Invocation dependency scope is closed");
            }
            return result;
        }
    }

    /** Releases invocation values and retires its adapters. Safe to call more than once. */
    @Override
    public void close() {
        IDependencyMap current = parent;
        if (current == null) {
            return;
        }
        synchronized (current) {
            if (parent != current) {
                return;
            }
            parent = null;
            owner.forgetInvocation(this);
            owner = null;
            local.clear();
        }
    }

    final class AccessMap implements IDependencyMap {
        <T> T getAccessInstance(Class<T> type) {
            return whileOpen(current -> {
                T existing = local.findInstance(type);
                if (existing != null || valueTypes.contains(type)) {
                    return require(type, existing);
                }
                CompositionBoundary boundary = type.getAnnotation(CompositionBoundary.class);
                if (boundary == null || !boundary.value().equals(DependencyAccessSourceLowerer.class.getName())) {
                    return require(type, current.findInstance(type));
                }
                try {
                    // Generated expanded access has a map constructor. Each instance captures
                    // this view instead of retaining a parent or sibling's generated access.
                    return local.registerInstance(type, type.getConstructor(IDependencyMap.class).newInstance(this));
                } catch (ReflectiveOperationException failure) {
                    throw new IllegalStateException("Cannot construct invocation access " + type.getName(), failure);
                }
            });
        }

        @Override
        public <T> IDependencyMetaData<?, ?> findMetaData(Class<T> type) {
            return whileOpen(current -> {
                IDependencyMetaData<?, ?> metadata = local.findMetaData(type);
                return metadata != null || type == null || valueTypes.contains(type) ? metadata : current.findMetaData(type);
            });
        }

        @Override
        public <T> T findInstance(Class<T> type) {
            return whileOpen(current -> {
                T instance = local.findInstance(type);
                return instance != null || type == null || valueTypes.contains(type) ? instance : current.findInstance(type);
            });
        }

        @Override
        public <T> T getInstance(Class<T> type) {
            return require(type, findInstance(type));
        }

        private <T> T require(Class<T> type, T instance) {
            Objects.requireNonNull(type, "dependencyType");
            if (instance == null) {
                throw new IllegalStateException("No dependency registered for " + type.getName());
            }
            return instance;
        }

        @Override
        public boolean isInstanceRegistered(Class<?> type) {
            return findMetaData(type) != null;
        }

        @Override
        public int getDependencyMapSize() {
            return whileOpen(ignored -> local.size());
        }

        @Override
        public boolean isDependencyMapEmpty() {
            return getDependencyMapSize() == 0;
        }

        @Override
        public void registerDependency(Class<?> type, IDependencyMetaData<?, ?> metadata) {
            throw readOnly();
        }

        @Override
        public <T> T registerInstance(Class<T> type, T instance) {
            throw readOnly();
        }

        @Override
        public <T> T registerInstance(Class<T> type, Supplier<? extends T> supplier) {
            throw readOnly();
        }

        @Override
        public <T> T registerFactory(Class<T> type, IDependencyFactory<? extends T> factory, Class<?>... aliases) {
            throw readOnly();
        }

        @Override
        public <T> T replaceInstance(Class<T> type, Supplier<? extends T> supplier) {
            throw readOnly();
        }

        @Override
        public void removeDependency(Class<?> type) {
            throw readOnly();
        }

        private UnsupportedOperationException readOnly() {
            return new UnsupportedOperationException("Use the invocation scope to bind adapters and publish values");
        }
    }
}
