package dev.chunkover.shandy.runtime;

/**
 * Lifecycle states for a platform rendering backend.
 *
 * <p>This is a backend-neutral state model. Loader adapters are responsible
 * for moving through these states as their real resources become available.</p>
 */
public enum BackendState {
    UNINITIALIZED,
    INITIALIZING,
    READY,
    INVALIDATING,
    RECREATING,
    SHUTTING_DOWN,
    FAILED
}
