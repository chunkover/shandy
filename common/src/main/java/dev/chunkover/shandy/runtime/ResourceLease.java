package dev.chunkover.shandy.runtime;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Scoped access to a resource registered in a {@link ResourceRegistry}.
 *
 * <p>The lease keeps the underlying allocation alive until it is closed,
 * even if the registry is invalidated in the meantime. The handle itself
 * becomes stale immediately on invalidation.</p>
 *
 * @param <T> backend-specific resource representation
 */
public final class ResourceLease<T> implements AutoCloseable {
    private final T value;
    private final Runnable releaser;
    private final AtomicBoolean closed = new AtomicBoolean();

    ResourceLease(T value, Runnable releaser) {
        this.value = Objects.requireNonNull(value, "value");
        this.releaser = Objects.requireNonNull(releaser, "releaser");
    }

    /**
     * Returns the borrowed value while this lease remains open.
     *
     * <p>Callers must not retain or use the returned value after closing this
     * lease. The lease cannot prevent a caller from keeping a previously
     * obtained reference, nor can it make concurrent use and close atomic.</p>
     */
    public T value() {
        if (closed.get()) {
            throw new IllegalStateException("Resource lease is closed");
        }
        return value;
    }

    public boolean isClosed() {
        return closed.get();
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            releaser.run();
        }
    }
}
