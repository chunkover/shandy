package dev.chunkover.shandy.runtime;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Owns the currently published compiled pipeline and retires replaced
 * pipelines only after all render operations holding a lease have completed.
 *
 * <p>All values are closed exactly once. The disposal dispatcher controls the
 * thread on which native pipeline destruction occurs. Use a dispatcher that
 * executes inline on the graphics thread and enqueues otherwise. Asynchronous
 * dispatchers are responsible for reporting failures after enqueueing.</p>
 *
 * @param <T> compiled, closeable backend pipeline
 */
public final class PipelineCache<T extends AutoCloseable> implements AutoCloseable {
    private final Object lock = new Object();
    private final Consumer<Runnable> disposalDispatcher;
    private Generation<T> current;
    private long nextGeneration = 1;
    private boolean closed;

    /** Creates a cache that disposes pipelines on the calling thread. */
    public PipelineCache(T initial) {
        this(initial, Runnable::run);
    }

    /**
     * Creates a cache with explicit native-resource disposal dispatch.
     *
     * <p>The dispatcher must not block waiting for work that requires the
     * calling thread. It should execute inline when already on the graphics
     * thread and enqueue otherwise.</p>
     */
    public PipelineCache(T initial, Consumer<Runnable> disposalDispatcher) {
        current = new Generation<>(1, Objects.requireNonNull(initial, "initial"));
        this.disposalDispatcher = Objects.requireNonNull(disposalDispatcher, "disposalDispatcher");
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
     * <p>The old pipeline is disposed immediately if it has no leases,
     * otherwise its final lease schedules disposal. The replacement remains
     * published if disposal dispatch fails.</p>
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
        disposeIfUnused(retired);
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
        disposeIfUnused(retired);
    }

    private void release(Generation<T> generation) {
        synchronized (lock) {
            if (generation.leases <= 0) {
                throw new IllegalStateException("Pipeline lease count underflow");
            }
            generation.leases--;
        }
        disposeIfUnused(generation);
    }

    private void disposeIfUnused(Generation<T> generation) {
        boolean shouldDispose;
        synchronized (lock) {
            shouldDispose = generation.retired && generation.leases == 0 && !generation.disposed;
            if (shouldDispose) {
                generation.disposed = true;
            }
        }
        if (shouldDispose) {
            disposalDispatcher.accept(() -> closeValue(generation));
        }
    }

    private static void closeValue(Generation<?> generation) {
        try {
            generation.value.close();
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException("Failed to close compiled pipeline generation "
                    + generation.id, failure);
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Pipeline cache is closed");
        }
    }

    private static final class Generation<T extends AutoCloseable> {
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
