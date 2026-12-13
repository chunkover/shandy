package dev.chunkover.shandy.runtime;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BackendLifecycleTest {
    @Test
    void acceptsNormalInitializationAndRecreation() {
        BackendLifecycle lifecycle = new BackendLifecycle();

        lifecycle.transitionTo(BackendState.INITIALIZING);
        lifecycle.transitionTo(BackendState.READY);
        lifecycle.transitionTo(BackendState.INVALIDATING);
        lifecycle.transitionTo(BackendState.RECREATING);
        lifecycle.transitionTo(BackendState.READY);

        assertEquals(BackendState.READY, lifecycle.state());
    }

    @Test
    void requiresShutdownBeforeReturningToUninitialized() {
        BackendLifecycle lifecycle = new BackendLifecycle();
        lifecycle.transitionTo(BackendState.INITIALIZING);
        lifecycle.transitionTo(BackendState.READY);
        lifecycle.transitionTo(BackendState.SHUTTING_DOWN);
        lifecycle.transitionTo(BackendState.UNINITIALIZED);

        assertEquals(BackendState.UNINITIALIZED, lifecycle.state());
    }

    @Test
    void rejectsExecutionReadinessShortcuts() {
        BackendLifecycle lifecycle = new BackendLifecycle();

        assertThrows(IllegalStateException.class,
                () -> lifecycle.transitionTo(BackendState.READY));
        assertThrows(IllegalStateException.class,
                () -> lifecycle.transitionTo(BackendState.RECREATING));
    }

    @Test
    void failedBackendCanOnlyProceedToShutdown() {
        BackendLifecycle lifecycle = new BackendLifecycle();
        lifecycle.transitionTo(BackendState.INITIALIZING);
        lifecycle.transitionTo(BackendState.FAILED);

        assertThrows(IllegalStateException.class,
                () -> lifecycle.transitionTo(BackendState.READY));

        lifecycle.transitionTo(BackendState.SHUTTING_DOWN);
        lifecycle.transitionTo(BackendState.UNINITIALIZED);
        assertEquals(BackendState.UNINITIALIZED, lifecycle.state());
    }
}
