package dev.chunkover.shandy.runtime;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;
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

    private static final class FakeBackend extends AbstractRenderBackend {
        private final AtomicInteger initializeCalls = new AtomicInteger();
        private final AtomicInteger shutdownCalls = new AtomicInteger();
        private final AtomicBoolean onRenderThread;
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
            this.onRenderThread = new AtomicBoolean(onRenderThread);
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
