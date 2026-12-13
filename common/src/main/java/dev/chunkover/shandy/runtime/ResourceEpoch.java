package dev.chunkover.shandy.runtime;

import java.util.Objects;

/**
 * Tracks resource validity across reloads, resizes, and backend recreation.
 *
 * <p>This class does not own or destroy GPU resources. Owners attach the
 * current token to handles and reject handles whose token is no longer current.</p>
 */
public final class ResourceEpoch {
    private long generation;

    public ResourceEpochToken currentToken() {
        synchronized (this) {
            return new ResourceEpochToken(generation);
        }
    }

    /**
     * Invalidates every token issued before this call.
     *
     * @return the token for the new generation
     */
    public synchronized ResourceEpochToken invalidate() {
        if (generation == Long.MAX_VALUE) {
            throw new IllegalStateException("Resource generation counter exhausted");
        }
        generation++;
        return new ResourceEpochToken(generation);
    }

    public synchronized boolean isCurrent(ResourceEpochToken token) {
        return token != null && token.generation() == generation;
    }

    /**
     * Throws when a handle belongs to an invalidated generation.
     */
    public void requireCurrent(ResourceEpochToken token) {
        Objects.requireNonNull(token, "token");
        if (!isCurrent(token)) {
            throw new IllegalStateException(
                    "Resource handle is stale: expected generation " + currentToken().generation()
                            + " but received " + token.generation());
        }
    }
}
