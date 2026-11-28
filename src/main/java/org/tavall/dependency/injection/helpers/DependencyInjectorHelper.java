/*
 * TJVD License (TJ Valentine’s Discretionary License) — Version 1.0 (2025)
 *
 * Copyright (c) 2025 Taheesh Valentine
 *
 * This source code is protected under the TJVD License.
 * SEE LICENSE.TXT
 */

package org.tavall.dependency.injection.helpers;

import org.tavall.dependency.IDependencyFactory;
import org.tavall.dependency.DependencyAccess;
import org.tavall.dependency.access.DependencyAccessSourceLowerer;
import org.tavall.dependency.annotations.CompositionBoundary;
import org.tavall.dependency.annotations.Inject;
import org.tavall.dependency.maps.interfaces.IDependencyMap;
import org.tavall.dependency.IDependencyInjectableInterface;
import org.tavall.dependency.annotations.DelegatesTo;
import org.tavall.dependency.annotations.DelegatesToInterface;
import org.tavall.dependency.annotations.ProvidedDependency;
import org.tavall.dependency.injection.helpers.interfaces.IDependencyInjectorHelper;
import org.tavall.dependency.maps.DependencyMap;
import org.tavall.dependency.metadata.DependencyMetaData;
import org.tavall.dependency.metadata.DependencyMetaDataHelper;
import org.tavall.dependency.metadata.interfaces.IDependencyMetaData;
import org.tavall.dependency.metadata.interfaces.IDependencyMetaDataHelper;
import org.tavall.dependency.metadata.wrappers.DependencyInstance;
import org.tavall.dependency.metadata.wrappers.DependencyInterface;
import org.tavall.dependency.metadata.wrappers.interfaces.IDependencyInstance;
import org.tavall.dependency.metadata.wrappers.interfaces.IDependencyInterface;
import org.tavall.logging.Log;
import org.tavall.logging.style.LogColor;

import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarFile;

/**
 * Scans packages for managed Tavall dependencies and Tavall-owned factories for provided dependencies.
 */
public class DependencyInjectorHelper<INTERFACE, INSTANCE>
        implements IDependencyInjectorHelper<INTERFACE, INSTANCE> {
    private static final ConcurrentHashMap<BootstrapKey, Set<Class<?>>> APPLICATION_BINDINGS =
            new ConcurrentHashMap<>();

    private final DependencyMap dependencyMap;
    private final java.util.Map<BootstrapKey, Set<Class<?>>> registeredBindings;

    /** Uses the application DI map for compatibility with existing bootstrap callers. */
    public DependencyInjectorHelper() {
        this(DependencyMap.getDependencyMap());
    }

    /**
     * Creates a bootstrap for the map owned by one module generation.
     *
     * @param dependencyMap the map provided by the owning runtime
     */
    public DependencyInjectorHelper(DependencyMap dependencyMap) {
        this.dependencyMap = java.util.Objects.requireNonNull(dependencyMap, "dependencyMap");
        registeredBindings = dependencyMap == DependencyMap.getDependencyMap()
                ? APPLICATION_BINDINGS : new java.util.HashMap<>();
    }

    private final Set<Class<?>> loadedInterfaces = ConcurrentHashMap.newKeySet();
    private final Set<Class<?>> loadedConcretes = ConcurrentHashMap.newKeySet();
    private final Set<Class<?>> loadedProviders = ConcurrentHashMap.newKeySet();
    @SuppressWarnings("rawtypes")
    private final IDependencyMetaDataHelper dependencyMetaDataHelper = new DependencyMetaDataHelper();

    String BASE_PACKAGE = "org.tavall";

    public void setBasePackage(String basePackage) {
        if (basePackage == null || basePackage.isBlank()) {
            throw new IllegalArgumentException("basePackage is required");
        }
        BASE_PACKAGE = basePackage;
    }

    @Override
    public void setupDISystem() {
        setupDISystem(getClass().getClassLoader());
    }

    @Override
    public void setupDISystem(ClassLoader loader) {
        synchronized (dependencyMap) {
            ClassLoader resolvedLoader = resolveClassLoader(loader);
            BootstrapKey bootstrapKey = bootstrapKey(resolvedLoader);
            if (!isBootstrapCurrent(bootstrapKey)) {
                runBootstrap(bootstrapKey, resolvedLoader, false);
            }
        }
    }

    @Override
    public void reloadDISystem() {
        reloadDISystem(getClass().getClassLoader());
    }

    @Override
    public void reloadDISystem(ClassLoader loader) {
        synchronized (dependencyMap) {
            ClassLoader resolvedLoader = resolveClassLoader(loader);
            BootstrapKey bootstrapKey = bootstrapKey(resolvedLoader);
            registeredBindings.remove(bootstrapKey);
            runBootstrap(bootstrapKey, resolvedLoader, true);
        }
    }

    private void runBootstrap(BootstrapKey bootstrapKey, ClassLoader loader, boolean reload) {
        Log.warn(reload
                ? "[DI] ===== DI System Reload Started ====="
                : "[DI] ===== DI System Initialization Started =====");

        loadedInterfaces.clear();
        loadedConcretes.clear();
        loadedProviders.clear();
        scanPackage(BASE_PACKAGE, loader);
        validateProvidedDeclarations();
        if (reload) {
            unregisterLoadedBindings();
        }
        java.util.Map<Class<?>, IDependencyMetaData<?, ?>> previous = new java.util.LinkedHashMap<>(dependencyMap);
        BootstrapInitialization initialization = new BootstrapInitialization(new LinkedHashSet<>());
        try {
            initialization.pending.addAll(publishAnnotatedDependencies(true));
            for (Class<?> providerType : loadedProviders) initializeProvider(providerType, initialization);
            for (IDependencyMetaData<?, ?> metadata : initialization.pending) initializeManaged(metadata, initialization);
            if (dependencyMap == DependencyMap.getDependencyMap()) {
                flushPendingCacheRegistryMetaData(loader);
            }
            registeredBindings.put(bootstrapKey, registeredBindingKeys());
        } catch (RuntimeException | Error failure) {
            registeredBindings.remove(bootstrapKey);
            initialization.restoreSuppliers(failure);
            rollbackBootstrap(previous, failure);
            throw failure;
        }

        Log.warn(reload
                ? "[DI] ===== DI System Reload Ended ====="
                : "[DI] ===== DI System Initialization Ended =====");
    }

    /** Removes only this scan's changed bindings and restores any displaced metadata. */
    private void rollbackBootstrap(java.util.Map<Class<?>, IDependencyMetaData<?, ?>> previous, Throwable failure) {
        DependencyMap map = dependencyMap;
        Set<Class<?>> bindings = registeredBindingKeys();
        for (Class<?> token : bindings) {
            IDependencyMetaData<?, ?> current = map.findMetaData(token);
            if (current != null && current != previous.get(token)) {
                try {
                    if (previous.containsValue(current)) map.remove(token, current);
                    else map.removeDependency(token);
                } catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
            }
        }
        for (Class<?> token : bindings) {
            IDependencyMetaData<?, ?> original = previous.get(token);
            if (original != null) map.registerDependency(token, original);
        }
    }

    @Override
    public void setupDISystem(Class<?> type) {
        if (type == null) {
            throw new IllegalArgumentException("type is required");
        }
        setupDISystem(type.getClassLoader());
    }

    @Override
    public void setupDISystem(Object entryPoint) {
        if (entryPoint == null) {
            throw new IllegalArgumentException("entryPoint is required");
        }
        setupDISystem(entryPoint.getClass());
    }

    private ClassLoader resolveClassLoader(ClassLoader loader) {
        if (loader != null) {
            return loader;
        }
        ClassLoader helperLoader = getClass().getClassLoader();
        if (helperLoader != null) {
            return helperLoader;
        }
        ClassLoader contextLoader = Thread.currentThread().getContextClassLoader();
        if (contextLoader != null) {
            return contextLoader;
        }
        throw new IllegalStateException("[DI] Unable to resolve a class loader for DI scanning");
    }

    private BootstrapKey bootstrapKey(ClassLoader loader) {
        return new BootstrapKey(BASE_PACKAGE, System.identityHashCode(loader));
    }

    private boolean isBootstrapCurrent(BootstrapKey bootstrapKey) {
        Set<Class<?>> expectedBindings = registeredBindings.get(bootstrapKey);
        if (expectedBindings == null || expectedBindings.isEmpty()) {
            return false;
        }
        return expectedBindings.stream()
                .allMatch(dependencyMap::isInstanceRegistered);
    }

    /**
     * Creates one metadata object per annotated concrete and maps every token to it.
     */
    @SuppressWarnings({"rawtypes", "unchecked", "deprecation"})
    public void registerDependenciesViaAnnotation() {
        Set<IDependencyMetaData<?, ?>> metadata = publishAnnotatedDependencies(false);
        metadata.forEach(IDependencyMetaData::initializeDependencyInstance);
    }

    @SuppressWarnings({"rawtypes", "unchecked", "deprecation"})
    private Set<IDependencyMetaData<?, ?>> publishAnnotatedDependencies(boolean reusePublished) {
        Log.warn("[DI-Helper] ====== Beginning annotation-driven DI registration ======");

        int registeredBindings = 0;
        Set<IDependencyMetaData<?, ?>> registeredMetaData = new LinkedHashSet<>();
        Set<RegisteredBinding> seenBindings = new LinkedHashSet<>();

        for (Class<?> concreteType : loadedConcretes) {
            Set<Class<?>> delegatedTypes = validDelegatedTypes(concreteType);
            if (delegatedTypes.isEmpty()) {
                continue;
            }

            Class<?> primaryType = delegatedTypes.iterator().next();
            IDependencyInterface wrappedType = new DependencyInterface(primaryType);
            IDependencyInstance wrappedConcrete = new DependencyInstance(concreteType);
            IDependencyMetaData dependencyMetaData = reusePublished ? existingManagedMetadata(concreteType, delegatedTypes) : null;
            if (dependencyMetaData == null) {
                dependencyMetaData = new DependencyMetaData(dependencyMap);
                dependencyMetaDataHelper.populateMetaData(dependencyMetaData, wrappedType, wrappedConcrete);
                if (dependencyMetaData.getDependencyInstance()
                        instanceof org.tavall.dependency.GenerationOwnedDependencyAccess owned) {
                    // Metadata publication bypasses registerInstance; bind before any declared input or lifecycle runs.
                    owned.bindDependencyGeneration(dependencyMap);
                } else if (dependencyMetaData.getDependencyInstance() instanceof org.tavall.dependency.IDependencyAccess access
                        && access.getDependencyMap() != dependencyMap) {
                    throw new IllegalArgumentException("Typed dependency access must use its owning generation map");
                }
                registeredMetaData.add(dependencyMetaData);
            }

            for (Class<?> delegatedType : delegatedTypes) {
                RegisteredBinding binding = new RegisteredBinding(delegatedType, concreteType);
                if (!seenBindings.add(binding)) {
                    continue;
                }
                dependencyMap.registerDependency(delegatedType, dependencyMetaData);
                registeredBindings++;
            }
        }

        Log.warn("[DI-Helper] Finished annotation DI registration, registered dependency bindings: "
                + registeredBindings);
        return registeredMetaData;
    }

    private IDependencyMetaData<?, ?> existingManagedMetadata(Class<?> concreteType, Set<Class<?>> tokens) {
        Set<IDependencyMetaData<?, ?>> candidates = new LinkedHashSet<>();
        for (Class<?> token : tokens) {
            IDependencyMetaData<?, ?> metadata = dependencyMap.findMetaData(token);
            if (metadata != null && metadata.getConcreteType() == concreteType) candidates.add(metadata);
        }
        if (candidates.isEmpty()) return null;
        if (candidates.size() != 1) throw new IllegalStateException("Conflicting metadata for " + concreteType.getName());
        IDependencyMetaData<?, ?> existing = candidates.iterator().next();
        for (Class<?> token : tokens) {
            IDependencyMetaData<?, ?> mapped = dependencyMap.findMetaData(token);
            if (mapped != null && mapped != existing) throw new IllegalStateException("Conflicting dependency token " + token.getName());
        }
        return existing;
    }

    /**
     * Creates third-party or otherwise foreign dependencies through Tavall-owned factories.
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public void registerProvidedDependencies() {
        validateProvidedDeclarations();
        DependencyMap map = dependencyMap;
        synchronized (map) {
            java.util.Map<Class<?>, IDependencyMetaData<?, ?>> previous = new java.util.LinkedHashMap<>(map);
            BootstrapInitialization initialization = new BootstrapInitialization(Set.of());
            try {
                for (Class<?> providerType : loadedProviders) initializeProvider(providerType, initialization);
            } catch (RuntimeException | Error failure) {
                initialization.restoreSuppliers(failure);
                rollbackBootstrap(previous, failure);
                throw failure;
            }
        }
    }

    private void validateProvidedDeclarations() {
        Set<Class<?>> producedTokens = new LinkedHashSet<>();
        Set<Class<?>> ordinaryTokens = new LinkedHashSet<>();
        loadedConcretes.forEach(type -> ordinaryTokens.addAll(validDelegatedTypes(type)));
        for (Class<?> providerType : loadedProviders) {
            if (hasDelegationAnnotation(providerType)) {
                throw new IllegalStateException("Dependency provider cannot also declare @DelegatesTo: " + providerType.getName());
            }
            if (!isConcrete(providerType) || !IDependencyFactory.class.isAssignableFrom(providerType)) {
                throw new IllegalArgumentException("@ProvidedDependency type must be a concrete IDependencyFactory: " + providerType.getName());
            }
            Set<Class<?>> tokens = resolveProvidedTypes(providerType);
            if (tokens.isEmpty()) throw new IllegalArgumentException("@ProvidedDependency requires at least one dependency token: " + providerType.getName());
            for (Class<?> token : tokens) {
                if (ordinaryTokens.contains(token)) throw new IllegalArgumentException("Ordinary and provided declarations both own " + token.getName());
                if (!producedTokens.add(token)) throw new IllegalArgumentException("Multiple provided factories declare " + token.getName());
            }
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void initializeProvider(Class<?> providerType, BootstrapInitialization initialization) {
        if (initialization.completedProviders.contains(providerType)) return;
        if (!initialization.activeProviders.add(providerType)) {
            throw new IllegalStateException("Cyclic provided dependency construction: " + providerType.getName());
        }
        try {
            DependencyMap map = dependencyMap;
            IDependencyFactory<?> factory = (IDependencyFactory<?>) map.findInstance(providerType);
            Set<Class<?>> tokens = resolveProvidedTypes(providerType);
            IDependencyMetaData<?, ?> liveProduct = restoreProvidedAliases(tokens);
            if (liveProduct != null) {
                initialization.completedProviders.add(providerType);
                if (factory == null) {
                    factory = instantiateProvider(providerType);
                    initializeDeclaredInputs(factory, initialization);
                    map.registerInstance((Class) providerType, factory);
                    if (liveProduct instanceof DependencyMetaData metadata && metadata.getDependencyMap() == map) {
                        initialization.rememberSupplier(metadata);
                        IDependencyFactory<?> reboundFactory = factory;
                        metadata.setDependencySupplier(reboundFactory::create);
                    }
                }
                return;
            }
            if (factory == null) factory = instantiateProvider(providerType);
            initializeDeclaredInputs(factory, initialization);
            Class<?> primaryType = tokens.iterator().next();
            Class<?>[] aliases = tokens.stream().skip(1).toArray(Class<?>[]::new);
            dependencyMap.registerFactoryWithInitialization((Class) primaryType, factory,
                    instance -> initializeDeclaredInputs(instance, initialization), aliases);
            initialization.completedProviders.add(providerType);
        } finally {
            initialization.activeProviders.remove(providerType);
        }
    }

    /** Repairs missing aliases through their existing metadata, without constructing another product. */
    private IDependencyMetaData<?, ?> restoreProvidedAliases(Set<Class<?>> tokens) {
        DependencyMap map = dependencyMap;
        Set<IDependencyMetaData<?, ?>> candidates = new LinkedHashSet<>();
        for (Class<?> token : tokens) {
            IDependencyMetaData<?, ?> metadata = map.findMetaData(token);
            if (metadata != null) candidates.add(metadata);
        }
        if (candidates.isEmpty()) return null;
        if (candidates.size() != 1) throw new IllegalStateException("Conflicting metadata for provided aliases");
        IDependencyMetaData<?, ?> metadata = candidates.iterator().next();
        for (Class<?> token : tokens) {
            if (!token.isInstance(metadata.getDependencyInstance())) throw new IllegalStateException("Invalid provided alias " + token.getName());
        }
        tokens.forEach(token -> map.registerDependency(token, metadata));
        return metadata;
    }

    private void initializeManaged(IDependencyMetaData<?, ?> metadata, BootstrapInitialization initialization) {
        if (!initialization.pending.contains(metadata) || initialization.completedMetadata.contains(metadata)) return;
        if (!initialization.activeMetadata.add(metadata)) {
            throw new IllegalStateException("Cyclic initialization for " + metadata.getConcreteType().getName());
        }
        try {
            initializeDeclaredInputs(metadata.getDependencyInstance(), initialization);
            metadata.initializeDependencyInstance();
            initialization.completedMetadata.add(metadata);
        } finally {
            initialization.activeMetadata.remove(metadata);
        }
    }

    private void initializeDeclaredInputs(Object instance, BootstrapInitialization initialization) {
        if (instance instanceof DependencyAccess<?> access) {
            initializeToken(access.getDependencyAccessType(), initialization, instance);
        }
        Class<?> current = instance.getClass();
        while (current != null && current != Object.class) {
            for (Field field : current.getDeclaredFields()) {
                Inject inject = field.getAnnotation(Inject.class);
                if (inject != null && !Modifier.isStatic(field.getModifiers())) {
                    if (!inject.optional() || dependencyMap.isInstanceRegistered(field.getType())
                            || providedTypeOwner(field.getType()) != null) initializeToken(field.getType(), initialization, instance);
                }
            }
            current = current.getSuperclass();
        }
    }

    private boolean isGeneratedAccess(Object instance) {
        if (!(instance instanceof org.tavall.dependency.IDependencyAccess)
                || instance instanceof DependencyAccess<?>) {
            return false;
        }
        CompositionBoundary boundary = instance.getClass().getAnnotation(CompositionBoundary.class);
        return boundary != null && DependencyAccessSourceLowerer.class.getName().equals(boundary.value());
    }

    private void initializeGeneratedInputs(Object access, BootstrapInitialization initialization, Object owner) {
        if (!initialization.activeAccess.add(access)) throw new IllegalStateException("Cyclic generated dependency access");
        try {
            for (Method method : access.getClass().getDeclaredMethods()) {
                if (Modifier.isPublic(method.getModifiers()) && !Modifier.isStatic(method.getModifiers())
                        && !method.isSynthetic() && method.getParameterCount() == 0
                        && method.getReturnType() != void.class && method.getReturnType() != IDependencyMap.class) {
                    initializeToken(method.getReturnType(), initialization, owner);
                }
            }
        } finally { initialization.activeAccess.remove(access); }
    }

    private Class<?> providedTypeOwner(Class<?> token) {
        return loadedProviders.stream().filter(type -> resolveProvidedTypes(type).contains(token)).findFirst().orElse(null);
    }

    private void initializeToken(Class<?> token, BootstrapInitialization initialization, Object requester) {
        IDependencyMetaData<?, ?> published = dependencyMap.findMetaData(token);
        if (published != null && published.getDependencyInstance() == requester) return;
        Class<?> provider = providedTypeOwner(token);
        if (provider != null) initializeProvider(provider, initialization);
        IDependencyMetaData<?, ?> metadata = dependencyMap.findMetaData(token);
        if (metadata == null) throw new IllegalStateException("No dependency registered for declared input " + token.getName());
        initializeManaged(metadata, initialization);
        if (isGeneratedAccess(metadata.getDependencyInstance())) {
            initializeGeneratedInputs(metadata.getDependencyInstance(), initialization, requester);
        }
    }

    /** Thread-confined state for one metadata publication/initialization pass; never a second container. */
    private static final class BootstrapInitialization {
        private final Set<IDependencyMetaData<?, ?>> pending;
        private final Set<IDependencyMetaData<?, ?>> completedMetadata = new LinkedHashSet<>();
        private final Set<IDependencyMetaData<?, ?>> activeMetadata = new LinkedHashSet<>();
        private final Set<Class<?>> completedProviders = new LinkedHashSet<>();
        private final Set<Class<?>> activeProviders = new LinkedHashSet<>();
        private final Set<Object> activeAccess = new LinkedHashSet<>();
        private final java.util.Map<DependencyMetaData<?, ?>, java.util.function.Supplier<?>> previousSuppliers = new java.util.LinkedHashMap<>();

        private void rememberSupplier(DependencyMetaData<?, ?> metadata) {
            if (!previousSuppliers.containsKey(metadata)) previousSuppliers.put(metadata, metadata.getDependencySupplier());
        }

        @SuppressWarnings({"rawtypes", "unchecked"})
        private void restoreSuppliers(Throwable failure) {
            previousSuppliers.forEach((metadata, supplier) -> {
                try { ((DependencyMetaData) metadata).setDependencySupplier(supplier); }
                catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
            });
        }

        private BootstrapInitialization(Set<IDependencyMetaData<?, ?>> pending) {
            this.pending = pending;
        }
    }

    private IDependencyFactory<?> instantiateProvider(Class<?> providerType) {
        try {
            Constructor<?> constructor = providerType.getDeclaredConstructor();
            constructor.setAccessible(true);
            return (IDependencyFactory<?>) constructor.newInstance();
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Failed to instantiate dependency provider "
                    + providerType.getName(), exception);
        }
    }

    private Set<Class<?>> resolveProvidedTypes(Class<?> providerType) {
        ProvidedDependency providedDependency = providerType.getAnnotation(ProvidedDependency.class);
        Set<Class<?>> dependencyTypes = new LinkedHashSet<>();
        if (providedDependency == null) {
            return dependencyTypes;
        }
        for (Class<?> dependencyType : providedDependency.value()) {
            if (dependencyType != null && dependencyType != Void.class) {
                dependencyTypes.add(dependencyType);
            }
        }
        return dependencyTypes;
    }

    private void unregisterLoadedBindings() {
        for (Class<?> concreteType : loadedConcretes) {
            validDelegatedTypes(concreteType)
                    .forEach(dependencyMap::removeDependency);
        }
        for (Class<?> providerType : loadedProviders) {
            dependencyMap.removeDependency(providerType);
            resolveProvidedTypes(providerType)
                    .forEach(dependencyMap::removeDependency);
        }
    }

    private Set<Class<?>> registeredBindingKeys() {
        Set<Class<?>> bindings = new LinkedHashSet<>();
        loadedConcretes.forEach(concreteType -> bindings.addAll(validDelegatedTypes(concreteType)));
        loadedProviders.forEach(providerType -> {
            bindings.add(providerType);
            bindings.addAll(resolveProvidedTypes(providerType));
        });
        return bindings;
    }

    private Set<Class<?>> validDelegatedTypes(Class<?> concreteType) {
        Set<Class<?>> delegatedTypes = resolveDelegatedTypes(concreteType);
        for (Class<?> delegatedType : delegatedTypes) {
            if (!delegatedType.isAssignableFrom(concreteType)) {
                throw new IllegalArgumentException("@DelegatesTo token " + delegatedType.getName()
                        + " is not assignable from " + concreteType.getName());
            }
        }
        return delegatedTypes;
    }

    @SuppressWarnings("deprecation")
    private Set<Class<?>> resolveDelegatedTypes(Class<?> concreteType) {
        Set<Class<?>> delegatedTypes = new LinkedHashSet<>();
        DelegatesTo delegatesTo = concreteType.getAnnotation(DelegatesTo.class);
        DelegatesToInterface legacyDelegatesTo = concreteType.getAnnotation(DelegatesToInterface.class);

        if (delegatesTo != null && legacyDelegatesTo != null) {
            throw new IllegalStateException("Dependency concrete cannot declare both @DelegatesTo and "
                    + "@DelegatesToInterface: " + concreteType.getName());
        }
        if (delegatesTo != null) {
            delegatedTypes.add(concreteType);
            Arrays.stream(delegatesTo.value())
                    .forEach(type -> addDelegatedType(delegatedTypes, type));
            return delegatedTypes;
        }
        if (legacyDelegatesTo == null) {
            return delegatedTypes;
        }

        delegatedTypes.add(concreteType);
        addDelegatedType(delegatedTypes, legacyDelegatesTo.value());
        addDelegatedType(delegatedTypes, legacyDelegatesTo.getLinkedInterface());
        Arrays.stream(legacyDelegatesTo.getLinkedInterfaces())
                .forEach(type -> addDelegatedType(delegatedTypes, type));
        return delegatedTypes;
    }

    private boolean hasDelegationAnnotation(Class<?> type) {
        return type.isAnnotationPresent(DelegatesTo.class)
                || type.isAnnotationPresent(DelegatesToInterface.class);
    }

    private void addDelegatedType(Set<Class<?>> delegatedTypes, Class<?> delegatedType) {
        if (delegatedType != null && delegatedType != Void.class) {
            delegatedTypes.add(delegatedType);
        }
    }

    private void flushPendingCacheRegistryMetaData(ClassLoader loader) {
        try {
            Class<?> registryClass = Class.forName(
                    "org.tavall.abstractcache.semantic.stats.CacheStatsRegistry",
                    true,
                    loader);
            Object registry = registryClass.getMethod("getInstance").invoke(null);
            registryClass.getMethod("flushPendingCacheRegistryMetaData").invoke(registry);
        } catch (ClassNotFoundException ignored) {
            // Tavall Cache is optional for DI bootstrap.
        } catch (ReflectiveOperationException exception) {
            Log.exception(exception);
        }
    }

    public boolean doesConcreteImplementInterface(Class<?> concrete, Class<?> targetInterface) {
        if (concrete == null || targetInterface == null) {
            return false;
        }
        return targetInterface.isAssignableFrom(concrete);
    }

    public boolean isClassLoadable(Class<?> dependencyClass) {
        if (dependencyClass == null) {
            return false;
        }
        try {
            Class.forName(dependencyClass.getName(), false, dependencyClass.getClassLoader());
            dependencyClass.getDeclaredMethods();
            return true;
        } catch (ClassNotFoundException | NoClassDefFoundError failure) {
            return false;
        }
    }

    public boolean isClassLoadable(IDependencyInterface<INTERFACE> dependencyInterface) {
        return dependencyInterface != null && isClassLoadable(dependencyInterface.getClass());
    }

    public boolean isClassLoadable(IDependencyInstance<INSTANCE> dependencyInstance) {
        return dependencyInstance != null && isClassLoadable(dependencyInstance.getClass());
    }

    private void processDependencyClasses(String className, ClassLoader loader) {
        try {
            Class<?> rawClass = Class.forName(className, false, loader);
            if (!isClassLoadable(rawClass)) {
                return;
            }

            if (rawClass.isAnnotationPresent(ProvidedDependency.class)) loadedProviders.add(rawClass);
            if (rawClass.isInterface()
                    && IDependencyInjectableInterface.class.isAssignableFrom(rawClass)) {
                loadedInterfaces.add(rawClass);
            } else if (isConcrete(rawClass)) {
                if (hasDelegationAnnotation(rawClass)) {
                    loadedConcretes.add(rawClass);
                }
            }
        } catch (Throwable ignored) {
            // Optional platform classes may be absent in a given runtime.
        }
    }

    public void scanDirectory(String pkg, File directory, ClassLoader loader) {
        File[] files = directory == null ? null : directory.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (file.isDirectory()) {
                scanDirectory(pkg + (pkg.isEmpty() ? "" : ".") + file.getName(), file, loader);
            } else if (file.getName().endsWith(".class")) {
                String className = pkg + (pkg.isEmpty() ? "" : ".")
                        + file.getName().replace(".class", "");
                processDependencyClasses(className, loader);
            }
        }
    }

    public void scanJar(File jarFile, String basePackage, ClassLoader loader) {
        if (jarFile == null || !jarFile.exists()) {
            return;
        }
        String prefix = basePackage.replace('.', '/') + "/";
        try (JarFile jar = new JarFile(jarFile)) {
            jar.stream()
                    .filter(entry -> !entry.isDirectory())
                    .filter(entry -> entry.getName().endsWith(".class"))
                    .filter(entry -> entry.getName().startsWith(prefix))
                    .forEach(entry -> processDependencyClasses(
                            entry.getName().replace('/', '.').replace(".class", ""),
                            loader));
        } catch (Throwable failure) {
            Log.error("[DI-Scan] Failed to scan JAR " + jarFile.getName());
            Log.exception(failure);
        }
    }

    public boolean isConcrete(Class<?> type) {
        if (type == null) {
            return false;
        }
        int modifiers = type.getModifiers();
        return !type.isInterface()
                && !Modifier.isAbstract(modifiers)
                && !type.isEnum()
                && !type.isAnnotation();
    }

    public void scanPackage(String basePackage, ClassLoader loader) {
        if (basePackage == null || basePackage.isBlank()) {
            return;
        }

        String path = basePackage.replace('.', '/');
        try {
            Enumeration<URL> resources = loader.getResources(path);
            while (resources.hasMoreElements()) {
                URL url = resources.nextElement();
                switch (url.getProtocol()) {
                    case "file" -> scanDirectory(basePackage, new File(url.toURI()), loader);
                    case "jar", "zip", "wsjar", "war", "zipfs", "vfs", "vfszip",
                            "bundleresource", "bundle" -> {
                        File jarFile = extractJarFile(url);
                        if (jarFile != null) {
                            scanJar(jarFile, basePackage, loader);
                        }
                    }
                    case "jrt" -> scanModulePath(basePackage);
                    default -> Log.warn("[DI-Scan] Unsupported protocol: " + url.getProtocol() + " @ " + url);
                }
            }
        } catch (Throwable failure) {
            Log.error("[DI-Scan] Failed to scan package " + basePackage);
            Log.exception(failure);
        }

        Log.info("[DI-Scan] " + LogColor.GRAY + "Loaded " + loadedInterfaces.size()
                + " compatibility interfaces, " + loadedConcretes.size()
                + " annotated concretes, and " + loadedProviders.size()
                + " provided dependency factories for package " + basePackage);
    }

    private void scanModulePath(String basePackage) {
        try {
            for (Module module : ModuleLayer.boot().modules()) {
                if (!module.isNamed() || !module.getPackages().contains(basePackage)) {
                    continue;
                }
                try (InputStream ignored = module.getResourceAsStream(basePackage.replace('.', '/') + "/")) {
                    Log.warn("[DI-Scan] JRT scanning is not fully implemented for: " + basePackage);
                }
            }
        } catch (Throwable failure) {
            Log.error("[DI-Scan] Failed to scan JRT module path for " + basePackage);
            Log.exception(failure);
        }
    }

    private File extractJarFile(URL url) {
        try {
            String external = url.toExternalForm();
            if (external.startsWith("jar:")) {
                external = external.substring(4);
            }
            int separatorIndex = external.indexOf("!/");
            if (separatorIndex != -1) {
                external = external.substring(0, separatorIndex);
            }
            if (external.startsWith("file:")) {
                external = external.substring(5);
            }
            return new File(URLDecoder.decode(external, StandardCharsets.UTF_8));
        } catch (Throwable failure) {
            Log.exception(failure);
            return null;
        }
    }

    private record BootstrapKey(String basePackage, int classLoaderIdentity) {
    }

    private record RegisteredBinding(Class<?> dependencyType, Class<?> concreteType) {
    }
}
