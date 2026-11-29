package org.tavall.dependency.injection.helpers;

import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.tavall.dependency.DependencyLoaderAccess;
import org.tavall.dependency.IDependencyAccess;
import org.tavall.dependency.injection.helpers.generationfixtures.GenerationProbeData;
import org.tavall.dependency.injection.helpers.generationfixtures.GenerationProductFactory;
import org.tavall.dependency.injection.helpers.generationfixtures.GenerationProductFactory.Product;
import org.tavall.dependency.injection.helpers.generationfixtures.GenerationReader;
import org.tavall.dependency.injection.helpers.generationfixtures.IGenerationReader;
import org.tavall.dependency.maps.DependencyMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class DependencyInjectorHelperBootstrapIntegrationTest {
    private final DependencyMap map = DependencyMap.getDependencyMap();
    private final GenerationProbeData probe = new GenerationProbeData();

    @BeforeEach
    void composeInputs() {
        map.clear();
        DependencyLoaderAccess.clear();
        map.registerInstance(GenerationProbeData.class, probe);
    }

    @AfterEach
    void clear() {
        map.clear();
        DependencyLoaderAccess.clear();
    }

    @Test
    void bindsBeforeLifecycleAndRepeatedSetupKeepsOneMetadataOwner() {
        DependencyInjectorHelper<Object, Object> bootstrap = bootstrap();
        bootstrap.setupDISystem(getClass().getClassLoader());
        IGenerationReader reader = map.getInstance(IGenerationReader.class);
        assertEquals("first", reader.read());
        assertEquals(List.of("first"), probe.initializedValues());
        assertSame(map.findMetaData(GenerationReader.class), map.findMetaData(IGenerationReader.class));
        bootstrap.setupDISystem(getClass().getClassLoader());
        assertSame(reader, map.getInstance(IGenerationReader.class));
        assertEquals(1, probe.initializedValues().size());
    }

    @Test
    void reloadRetiresTheOldConsumerAndInitializesItsReplacement() {
        DependencyInjectorHelper<Object, Object> bootstrap = bootstrap();
        bootstrap.setupDISystem(getClass().getClassLoader());
        IGenerationReader original = map.getInstance(IGenerationReader.class);
        probe.value("reloaded");
        bootstrap.reloadDISystem(getClass().getClassLoader());
        IGenerationReader replacement = map.getInstance(IGenerationReader.class);
        assertNotSame(original, replacement);
        assertThrows(IllegalStateException.class, original::read);
        assertEquals("reloaded", replacement.read());
        assertEquals(List.of("first", "reloaded"), probe.initializedValues());
    }

    @Test
    void clearPreventsOldConsumerAccessAfterFreshBootstrap() {
        DependencyInjectorHelper<Object, Object> bootstrap = bootstrap();
        bootstrap.setupDISystem(getClass().getClassLoader());
        IGenerationReader retired = map.getInstance(IGenerationReader.class);
        map.clear();
        probe.value("replacement");
        map.registerInstance(GenerationProbeData.class, probe);
        bootstrap.setupDISystem(getClass().getClassLoader());
        assertThrows(IllegalStateException.class, retired::read);
        assertEquals("replacement", map.getInstance(IGenerationReader.class).read());
    }

    @Test
    void failedLifecycleRollsBackAndRetiresTheNewOwnedConsumer() {
        probe.failInitialization(true);
        DependencyInjectorHelper<Object, Object> bootstrap = bootstrap();
        assertThrows(IllegalStateException.class, () -> bootstrap.setupDISystem(getClass().getClassLoader()));
        GenerationReader failed = probe.consumers().getLast();
        assertTrue(failed.isDependencyGenerationRetired());
        assertThrows(IllegalStateException.class, failed::read);
        assertNull(map.findInstance(IGenerationReader.class));
        assertNull(map.findInstance(GenerationReader.class));
        assertSame(probe, map.findInstance(GenerationProbeData.class));
        probe.failInitialization(false);
        bootstrap.setupDISystem(getClass().getClassLoader());
        assertEquals("first", map.getInstance(IGenerationReader.class).read());
    }

    @Test
    void concurrentBootstrapsWithTheSamePackageAndClassLoaderUseIndependentGraphs() throws Exception {
        DependencyMap first = generation("first generation");
        DependencyMap second = generation("second generation");
        DependencyInjectorHelper<Object, Object> firstBootstrap = bootstrap(first);
        DependencyInjectorHelper<Object, Object> secondBootstrap = bootstrap(second);
        CyclicBarrier start = new CyclicBarrier(2);
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var firstSetup = workers.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                firstBootstrap.setupDISystem();
                return first.getInstance(Product.class);
            });
            var secondSetup = workers.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                secondBootstrap.setupDISystem();
                return second.getInstance(Product.class);
            });

            assertEquals("first generation", firstSetup.get(10, TimeUnit.SECONDS).value());
            assertEquals("second generation", secondSetup.get(10, TimeUnit.SECONDS).value());
            assertNotSame(first.getInstance(GenerationReader.class), second.getInstance(GenerationReader.class));
            assertNotSame(first.getInstance(GenerationProductFactory.class),
                    second.getInstance(GenerationProductFactory.class));
            assertSame(first.findMetaData(IGenerationReader.class), first.findMetaData(GenerationReader.class));
            assertNull(map.findInstance(IGenerationReader.class));
            assertNull(map.findInstance(Product.class));
        } finally {
            first.clear();
            second.clear();
        }
    }

    @Test
    void reloadingOneGenerationAndReplacingItsMapLeaveItsPeerUntouched() {
        DependencyMap first = generation("original");
        DependencyMap peer = generation("peer");
        DependencyMap replacement = generation("replacement");
        try {
            var firstBootstrap = bootstrap(first);
            firstBootstrap.setupDISystem();
            bootstrap(peer).setupDISystem();
            var originalReader = first.getInstance(IGenerationReader.class);
            var originalFactory = first.getInstance(GenerationProductFactory.class);
            var peerReader = peer.getInstance(IGenerationReader.class);
            var peerProduct = peer.getInstance(Product.class);

            first.getInstance(GenerationProbeData.class).value("reload");
            firstBootstrap.reloadDISystem();

            assertThrows(IllegalStateException.class, originalReader::read);
            assertThrows(IllegalStateException.class, originalFactory::create);
            assertEquals("reload", first.getInstance(Product.class).value());
            var reloadedReader = first.getInstance(IGenerationReader.class);
            first.clear();
            bootstrap(replacement).setupDISystem();

            assertThrows(IllegalStateException.class, reloadedReader::read);
            assertNull(first.findInstance(IGenerationReader.class));
            assertThrows(IllegalStateException.class, () -> first.getInstance(GenerationReader.class));
            assertEquals("replacement", replacement.getInstance(Product.class).value());
            assertSame(peerReader, peer.getInstance(IGenerationReader.class));
            assertSame(peerProduct, peer.getInstance(Product.class));
            assertEquals("peer", peerReader.read());
        } finally {
            first.clear();
            peer.clear();
            replacement.clear();
        }
    }

    @Test
    void missingInputsDoNotFallBackToGlobalOrSiblingAndExplicitSharingWorks() {
        bootstrap().setupDISystem();
        DependencyMap first = generation("shared");
        DependencyMap second = new DependencyMap();
        try {
            bootstrap(first).setupDISystem();
            var secondBootstrap = bootstrap(second);
            assertThrows(IllegalStateException.class, secondBootstrap::setupDISystem);
            assertNull(second.findInstance(IGenerationReader.class));
            assertNull(second.findInstance(GenerationProductFactory.class));
            assertNull(second.findInstance(Product.class));
            assertEquals("first", map.getInstance(Product.class).value());
            assertEquals("shared", first.getInstance(Product.class).value());

            second.registerDependency(GenerationProbeData.class, first.findMetaData(GenerationProbeData.class));
            secondBootstrap.setupDISystem();
            assertEquals("shared", second.getInstance(Product.class).value());
            assertNotSame(first.getInstance(IGenerationReader.class), second.getInstance(IGenerationReader.class));
        } finally {
            first.clear();
            second.clear();
        }
    }

    @Test
    void typedInstanceAndFactoryProductCannotRegisterWithAnotherMap() {
        DependencyMap first = new DependencyMap();
        DependencyMap second = new DependencyMap();
        IDependencyAccess firstAccess = new IDependencyAccess() {
            @Override
            public DependencyMap getDependencyMap() {
                return first;
            }
        };
        first.registerInstance(IDependencyAccess.class, firstAccess);

        assertThrows(IllegalArgumentException.class, () -> second.registerInstance(IDependencyAccess.class, firstAccess));
        assertThrows(IllegalArgumentException.class, () -> second.registerFactory(IDependencyAccess.class, () -> firstAccess));
        assertNull(second.findInstance(IDependencyAccess.class));
        assertSame(firstAccess, first.getInstance(IDependencyAccess.class));
    }

    private DependencyMap generation(String value) {
        DependencyMap generation = new DependencyMap();
        GenerationProbeData data = new GenerationProbeData();
        data.value(value);
        generation.registerInstance(GenerationProbeData.class, data);
        return generation;
    }

    private DependencyInjectorHelper<Object, Object> bootstrap() {
        return bootstrap(map);
    }

    private DependencyInjectorHelper<Object, Object> bootstrap(DependencyMap target) {
        DependencyInjectorHelper<Object, Object> bootstrap = new DependencyInjectorHelper<>(target);
        bootstrap.setBasePackage("org.tavall.dependency.injection.helpers.generationfixtures");
        return bootstrap;
    }
}
