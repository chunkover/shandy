package dev.chunkover.shandy.runtime;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Owns the currently published compiled pipeline and retires replaced
 * pipelines only after all render operations holding a lease have completed.
 *
 * <p>All values are closed exactly once. The cache does not choose a thread:
 * callers must invoke {@link #replace(AutoCloseable)} and {@link #close()} on
 * the graphics thread, and must close leases on a thread where closing the
 * retired pipeline is permitted.</p>
 *
 * @param <T> compiled, closeable backend pipeline
 */
public final class PipelineCache<T extends AutoCloseable> implements AutoCloseable {
    private final Object lock = new Object();
    private Generation<T> current;
    private long nextGeneration = 1;
    private boolean closed;

    public PipelineCache(T initial) {
        current = new Generation<>(1, Objects.requireNonNull(initial, "initial"));
    }

    /** Acquires the currently published pipeline. */
    public Lease<T> acquire() {
        synchronized (lock) {
            ensureOpen();
            current.leases++;
            return new Lease<>(this, current);
        }
    }

    /**
     * Atomically publishes a fully constructed replacement.
     *
     * <p>The old pipeline is closed immediately if it has no leases, otherwise
     * its final lease performs the close. If closing the old pipeline fails,
     * the replacement remains published and the close failure is propagated.</p>
     *
     * @return the generation number assigned to the replacement
     */
    public long replace(T replacement) {
        Objects.requireNonNull(replacement, "replacement");
        Generation<T> retired;
        long generation;
        synchronized (lock) {
            ensureOpen();
            if (replacement == current.value) {
                throw new IllegalArgumentException("Replacement must be a distinct pipeline");
            }
            generation = ++nextGeneration;
            retired = current;
            current = new Generation<>(generation, replacement);
            retired.retired = true;
        }
        closeIfUnused(retired);
        return generation;
    }

    /** Returns the generation currently published. */
    public long generation() {
        synchronized (lock) {
            ensureOpen();
            return current.id;
        }
    }

    /** Retires the current pipeline and rejects future acquisitions/replacements. */
    @Override
    public void close() {
        Generation<T> retired;
        synchronized (lock) {
            if (closed) {
                return;
            }
            closed = true;
            retired = current;
            retired.retired = true;
        }
        closeIfUnused(retired);
    }

    private void release(Generation<T> generation) {
        synchronized (lock) {
            if (generation.leases <= 0) {
                throw new IllegalStateException("Pipeline lease count underflow");
            }
            generation.leases--;
        }
        closeIfUnused(generation);
    }

    private void closeIfUnused(Generation<T> generation) {
        boolean shouldClose;
        synchronized (lock) {
            shouldClose = generation.retired && generation.leases == 0 && !generation.disposed;
            if (shouldClose) {
                generation.disposed = true;
            }
        }
        if (shouldClose) {
            try {
                generation.value.close();
            } catch (RuntimeException | Error failure) {
                throw failure;
            } catch (Exception failure) {
                throw new IllegalStateException("Failed to close compiled pipeline generation "
                        + generation.id, failure);
            }
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Pipeline cache is closed");
        }
    }

    private static final class Generation<T> {
        private final long id;
        private final T value;
        private int leases;
        private boolean retired;
        private boolean disposed;

        private Generation(long id, T value) {
            this.id = id;
            this.value = value;
        }
    }

    /** A scoped reference that keeps one compiled pipeline generation alive. */
    public static final class Lease<T extends AutoCloseable> implements AutoCloseable {
        private final PipelineCache<T> owner;
        private final Generation<T> generation;
        private final AtomicBoolean closed = new AtomicBoolean();

        private Lease(PipelineCache<T> owner, Generation<T> generation) {
            this.owner = owner;
            this.generation = generation;
        }

        public T value() {
            if (closed.get()) {
                throw new IllegalStateException("Pipeline lease is closed");
            }
            return generation.value;
        }

        public long generation() {
            if (closed.get()) {
                throw new IllegalStateException("Pipeline lease is closed");
            }
            return generation.id;
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                owner.release(generation);
            }
        }
    }
}
