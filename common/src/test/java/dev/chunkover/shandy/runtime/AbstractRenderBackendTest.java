package dev.chunkover.shandy.runtime;

import org.junit.jupiter.api.Test;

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

    private static final class FakeBackend extends AbstractRenderBackend {
        private final AtomicInteger initializeCalls = new AtomicInteger();
        private final AtomicInteger shutdownCalls = new AtomicInteger();
        private boolean failInitialization;
        private int failShutdownCount;

        private FakeBackend(boolean onRenderThread) {
            super(
                    BackendCapabilities.of(RenderCapability.CUSTOM_RENDER_PASSES),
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
