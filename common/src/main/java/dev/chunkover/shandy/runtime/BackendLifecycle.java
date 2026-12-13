package dev.chunkover.shandy.runtime;

import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Validates backend lifecycle transitions without owning platform resources.
 *
 * <p>Adapters should update this model only after the corresponding operation
 * has reached the stated state. Failed operations should transition to
 * {@link BackendState#FAILED} rather than reporting a partially ready backend.</p>
 */
public final class BackendLifecycle {
    private static final Map<BackendState, Set<BackendState>> ALLOWED_TRANSITIONS = Map.of(
            BackendState.UNINITIALIZED, EnumSet.of(BackendState.INITIALIZING),
            BackendState.INITIALIZING, EnumSet.of(
                    BackendState.READY, BackendState.FAILED, BackendState.SHUTTING_DOWN),
            BackendState.READY, EnumSet.of(
                    BackendState.INVALIDATING, BackendState.FAILED, BackendState.SHUTTING_DOWN),
            BackendState.INVALIDATING, EnumSet.of(
                    BackendState.RECREATING, BackendState.FAILED, BackendState.SHUTTING_DOWN),
            BackendState.RECREATING, EnumSet.of(
                    BackendState.READY, BackendState.FAILED, BackendState.SHUTTING_DOWN),
            BackendState.FAILED, EnumSet.of(BackendState.SHUTTING_DOWN),
            BackendState.SHUTTING_DOWN, EnumSet.of(BackendState.UNINITIALIZED, BackendState.FAILED)
    );

    private BackendState state = BackendState.UNINITIALIZED;

    public synchronized BackendState state() {
        return state;
    }

    public synchronized void transitionTo(BackendState next) {
        Objects.requireNonNull(next, "next");
        if (!ALLOWED_TRANSITIONS.get(state).contains(next)) {
            throw new IllegalStateException(
                    "Invalid backend lifecycle transition: " + state + " -> " + next);
        }
        state = next;
    }
}
