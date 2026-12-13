package dev.chunkover.shandy.runtime;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Owns the currently published compiled pipeline and retires replaced
 * pipelines only after all render operations holding a lease have completed.
 *
 * <p>The cache may start empty so a runtime can be constructed before its
 * first resource-pack compilation succeeds. Until the first publication,
 * {@link #tryAcquire()} returns an empty result and {@link #acquire()} fails
 * fast. All values are closed exactly once. The disposal dispatcher controls
 * the thread on which native pipeline destruction occurs.</p>
 *
 * @param <T> compiled, closeable backend pipeline
 */
public final class PipelineCache<T extends AutoCloseable> implements AutoCloseable {
    private final Object lock = new Object();
    private final Consumer<Runnable> disposalDispatcher;
    private Generation<T> current;
    private long nextGeneration;
    private boolean closed;

    /** Creates an empty cache that disposes pipelines on the calling thread. */
    public PipelineCache() {
        this.disposalDispatcher = Runnable::run;
    }

    /** Creates an empty cache with explicit native-resource disposal dispatch. */
    public static <T extends AutoCloseable> PipelineCache<T> empty(
            Consumer<Runnable> disposalDispatcher
    ) {
        return new PipelineCache<>(null, disposalDispatcher, true);
    }

    /** Creates a cache with an initial published pipeline. */
    public PipelineCache(T initial) {
        this(initial, Runnable::run);
    }

    /** Creates a cache with an initial pipeline and explicit disposal dispatch. */
    public PipelineCache(T initial, Consumer<Runnable> disposalDispatcher) {
        this(initial, disposalDispatcher, false);
    }

    private PipelineCache(
            T initial,
            Consumer<Runnable> disposalDispatcher,
            boolean empty
    ) {
        this.disposalDispatcher = Objects.requireNonNull(disposalDispatcher, "disposalDispatcher");
        if (!empty) {
            current = new Generation<>(1, Objects.requireNonNull(initial, "initial"));
            nextGeneration = 1;
        }
    }

    /** Acquires the currently published pipeline, failing if the cache is empty. */
    public Lease<T> acquire() {
        synchronized (lock) {
            ensureOpen();
            if (current == null) {
                throw new IllegalStateException("No compiled pipeline has been published");
            }
            current.leases++;
            return new Lease<>(this, current);
        }
    }

    /** Acquires the current pipeline when one has been published. */
    public Optional<Lease<T>> tryAcquire() {
        synchronized (lock) {
            ensureOpen();
            if (current == null) {
                return Optional.empty();
            }
            current.leases++;
            return Optional.of(new Lease<>(this, current));
        }
    }

    /**
     * Atomically publishes a fully constructed replacement.
     *
     * @return the generation number assigned to the replacement
     */
    public long replace(T replacement) {
        Objects.requireNonNull(replacement, "replacement");
        Generation<T> retired;
        long generation;
        synchronized (lock) {
            ensureOpen();
            if (current != null && replacement == current.value) {
                throw new IllegalArgumentException("Replacement must be a distinct pipeline");
            }
            generation = nextGeneration = Math.incrementExact(nextGeneration);
            retired = current;
            current = new Generation<>(generation, replacement);
            if (retired != null) {
                retired.retired = true;
            }
        }
        if (retired != null) {
            disposeIfUnused(retired);
        }
        return generation;
    }

    /** Returns the current generation, or zero before the first publication. */
    public long generation() {
        synchronized (lock) {
            ensureOpen();
            return nextGeneration;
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
            current = null;
            if (retired != null) {
                retired.retired = true;
            }
        }
        if (retired != null) {
            disposeIfUnused(retired);
        }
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
