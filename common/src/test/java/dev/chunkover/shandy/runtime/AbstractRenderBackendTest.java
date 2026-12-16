package dev.chunkover.shandy.runtime;

import org.junit.jupiter.api.Test;

import dev.chunkover.shandy.api.RenderResourceDescriptor;
import dev.chunkover.shandy.api.TransientResourcePlanner;
import dev.chunkover.shandy.api.VersionedRenderGraph;
import dev.chunkover.shandy.api.VersionedRenderGraphCompiler;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class AbstractRenderBackendTest {
    @Test
    void initializesAndClosesOnRenderThread() {
        FakeBackend backend = new FakeBackend(true);

        backend.initialize();
        assertEquals(BackendState.READY, backend.state());
        assertEquals(1, backend.initializeCalls.get());

        backend.close();
        assertEquals(BackendState.UNINITIALIZED, backend.state());
        assertEquals(1, backend.shutdownCalls.get());

        backend.close();
        assertEquals(1, backend.shutdownCalls.get());
    }

    @Test
    void rejectsLifecycleOperationsOffRenderThread() {
        FakeBackend backend = new FakeBackend(false);

        assertThrows(IllegalStateException.class, backend::initialize);
        assertEquals(BackendState.UNINITIALIZED, backend.state());

        assertThrows(IllegalStateException.class, backend::close);
        assertEquals(BackendState.UNINITIALIZED, backend.state());
    }

    @Test
    void failedInitializationCanBeCleanedUp() {
        FakeBackend backend = new FakeBackend(true);
        backend.failInitialization = true;

        assertThrows(IllegalStateException.class, backend::initialize);
        assertEquals(BackendState.FAILED, backend.state());
        assertEquals(1, backend.initializeCalls.get());

        backend.close();
        assertEquals(BackendState.UNINITIALIZED, backend.state());
        assertEquals(1, backend.shutdownCalls.get());
    }

    @Test
    void failedShutdownCanBeRetried() {
        FakeBackend backend = new FakeBackend(true);
        backend.initialize();
        backend.failShutdownCount = 1;

        assertThrows(IllegalStateException.class, backend::close);
        assertEquals(BackendState.FAILED, backend.state());

        backend.close();
        assertEquals(BackendState.UNINITIALIZED, backend.state());
        assertEquals(2, backend.shutdownCalls.get());
    }

    @Test
    void rejectsDoubleInitialization() {
        FakeBackend backend = new FakeBackend(true);
        backend.initialize();

        assertThrows(IllegalStateException.class, backend::initialize);
        assertEquals(1, backend.initializeCalls.get());
    }

    @Test
    void exposesImmutableDeclaredCapabilities() {
        FakeBackend backend = new FakeBackend(true);

        assertTrue(backend.capabilities().supports(RenderCapability.CUSTOM_RENDER_PASSES));
        assertThrows(UnsupportedOperationException.class,
                () -> backend.capabilities().supported().clear());
    }


    @Test
    void backendCloseInvalidatesResourcesAndDefersDestructionUntilLeaseCloses() {
        FakeBackend backend = new FakeBackend(true);
        AtomicInteger destroyed = new AtomicInteger();
        backend.initialize();

        ResourceHandle handle = backend.registerResource(
                "test/texture",
                ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT,
                new Object(),
                destroyed::incrementAndGet
        );
        ResourceLease<Object> lease = backend.acquireResource(handle);

        backend.close();

        assertEquals(BackendState.UNINITIALIZED, backend.state());
        assertEquals(0, backend.registeredResourceCount());
        assertEquals(0, destroyed.get());
        assertThrows(IllegalStateException.class, () -> backend.acquireResource(handle));

        assertNotNull(lease.value());
        lease.close();
        assertEquals(1, destroyed.get());
    }

    @Test
    void materializesTransientGraphResourcesThroughBackendRegistry() {
        FakeBackend backend = new FakeBackend(true);
        AtomicInteger destroyed = new AtomicInteger();
        backend.initialize();

        var scene = new RenderResourceDescriptor("test:scene",
                RenderResourceDescriptor.Format.RGBA8, 1280, 720, 1,
                Set.of(RenderResourceDescriptor.Usage.SAMPLED),
                RenderResourceDescriptor.Ownership.IMPORTED);
        var target = new RenderResourceDescriptor("test:target",
                RenderResourceDescriptor.Format.RGBA8, 1280, 720, 1,
                Set.of(RenderResourceDescriptor.Usage.SAMPLED,
                        RenderResourceDescriptor.Usage.COLOR_ATTACHMENT),
                RenderResourceDescriptor.Ownership.TRANSIENT);
        var color = VersionedRenderGraph.SlotType.anyColor();
        var graph = new VersionedRenderGraph(List.of(scene, target), List.of(
                new VersionedRenderGraph.Pass("test:copy",
                        List.of(new VersionedRenderGraph.InputSlot("source",
                                new VersionedRenderGraph.ResourceVersion("test:scene", 0), color)),
                        List.of(new VersionedRenderGraph.OutputSlot("target",
                                new VersionedRenderGraph.ResourceVersion("test:target", 1), color)))));
        var plan = TransientResourcePlanner.plan(VersionedRenderGraphCompiler.compile(graph));
        var allocations = backend.allocateTransientResources(plan,
                new TransientResourceAllocator.ResourceFactory<>() {
                    @Override public Object create(RenderResourceDescriptor descriptor) {
                        return new Object();
                    }
                    @Override public void destroy(Object resource) {
                        destroyed.incrementAndGet();
                    }
                });

        assertEquals(1, allocations.physicalAllocationCount());
        assertEquals(1, backend.registeredResourceCount());
        try (var lease = allocations.acquire(
                new VersionedRenderGraph.ResourceVersion("test:target", 1))) {
            assertNotNull(lease.value());
        }
        allocations.close();
        assertEquals(0, backend.registeredResourceCount());
        assertEquals(1, destroyed.get());
        backend.close();
    }

    @Test
    void explicitResourceInvalidationRequiresRenderThread() {
        FakeBackend backend = new FakeBackend(false);

        assertThrows(IllegalStateException.class, backend::invalidateResources);
    }

    @Test
    void shutdownFailureStillInvalidatesResources() {
        FakeBackend backend = new FakeBackend(true);
        AtomicInteger destroyed = new AtomicInteger();
        backend.initialize();
        backend.registerResource(
                "test/owned",
                ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT,
                new Object(),
                destroyed::incrementAndGet
        );
        backend.failShutdownCount = 1;

        assertThrows(IllegalStateException.class, backend::close);
        assertEquals(1, destroyed.get());
        assertEquals(BackendState.FAILED, backend.state());

        backend.close();
        assertEquals(BackendState.UNINITIALIZED, backend.state());
    }

    @Test
    void allocatesBuffersOnlyWhenBackendAdvertisesRequiredCapabilities() {
        FakeBackend unsupported = new FakeBackend(true);
        unsupported.initialize();
        var descriptor = new dev.chunkover.shandy.api.BufferResourceDescriptor(
                "test:buffer", 1000, 256,
                Set.of(dev.chunkover.shandy.api.BufferResourceDescriptor.Usage.STORAGE),
                dev.chunkover.shandy.api.BufferResourceDescriptor.Lifetime.TRANSIENT);
        assertThrows(UnsupportedOperationException.class, () -> unsupported.allocateBufferResource(
                descriptor, ignored -> new Object()));
        unsupported.close();

        FakeBackend supported = new FakeBackend(true, BackendCapabilities.of(
                RenderCapability.BUFFER_RESOURCES, RenderCapability.STORAGE_RESOURCES));
        AtomicInteger destroyed = new AtomicInteger();
        supported.initialize();
        var allocation = supported.allocateBufferResource(descriptor,
                new BufferResourceAllocator.ResourceFactory<Object>() {
                    @Override public Object create(dev.chunkover.shandy.api.BufferResourceDescriptor value) {
                        return new Object();
                    }
                    @Override public void destroy(Object value) { destroyed.incrementAndGet(); }
                });
        assertEquals(1, supported.registeredResourceCount());
        var lease = allocation.acquire();
        allocation.close();
        assertEquals(0, destroyed.get());
        lease.close();
        assertEquals(1, destroyed.get());
        supported.close();
    }

    private static final class FakeBackend extends AbstractRenderBackend {
        private final AtomicInteger initializeCalls = new AtomicInteger();
        private final AtomicInteger shutdownCalls = new AtomicInteger();
        private boolean failInitialization;
        private int failShutdownCount;

        private FakeBackend(boolean onRenderThread) {
            this(onRenderThread, BackendCapabilities.of(RenderCapability.CUSTOM_RENDER_PASSES));
        }

        private FakeBackend(boolean onRenderThread, BackendCapabilities capabilities) {
            super(
                    capabilities,
                    new RenderThreadExecutor() {
                        @Override
                        public boolean isRenderThread() {
                            return onRenderThread;
                        }

                        @Override
                        public java.util.concurrent.CompletableFuture<Void> submit(Runnable task) {
                            throw new UnsupportedOperationException("Not used by this test");
                        }
                    }
            );
        }

        @Override
        protected void onInitialize() {
            initializeCalls.incrementAndGet();
            if (failInitialization) {
                throw new IllegalStateException("simulated initialization failure");
            }
        }

        @Override
        protected void onShutdown() {
            shutdownCalls.incrementAndGet();
            if (failShutdownCount > 0) {
                failShutdownCount--;
                throw new IllegalStateException("simulated shutdown failure");
            }
        }
    }
}
