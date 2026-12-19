package dev.chunkover.shandy.runtime;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Owns the currently published compiled pipeline and retires replaced
 * pipelines only after all render operations holding a lease have completed.
 *
 * <p>The cache may start empty so a runtime can be constructed before its
 * first resource-pack compilation succeeds. Until the first publication,
 * {@link #tryAcquire()} returns an empty result and {@link #acquire()} fails
 * fast. Values are closed at most once. The disposal dispatcher controls the
 * thread on which native pipeline destruction occurs.</p>
 *
 * <p>If dispatch rejects a disposal task before it starts, the retired
 * generation remains owned by the cache. Calling {@link #close()} again
 * retries those pending dispatches. A close operation that has started and
 * then fails is not retried because an AutoCloseable may have partially
 * released its native resources.</p>
 *
 * @param <T> compiled, closeable backend pipeline
 */
public final class PipelineCache<T extends AutoCloseable> implements AutoCloseable {
    private final Object lock = new Object();
    private final Consumer<Runnable> disposalDispatcher;
    private final Set<Generation<T>> retiredGenerations = new HashSet<>();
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
            retireLocked(retired);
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

    /**
     * Retires the current pipeline and rejects future acquisitions/replacements.
     *
     * <p>Repeated calls retry generations whose disposal dispatch was rejected
     * before the task started. They do not retry a close operation that itself
     * failed after starting.</p>
     */
    @Override
    public void close() {
        List<Generation<T>> pending;
        synchronized (lock) {
            if (!closed) {
                closed = true;
                retireLocked(current);
                current = null;
            }
            pending = new ArrayList<>(retiredGenerations);
        }
        RuntimeException runtimeFailure = null;
        Error errorFailure = null;
        for (Generation<T> generation : pending) {
            try {
                disposeIfUnused(generation);
            } catch (RuntimeException failure) {
                if (runtimeFailure == null) runtimeFailure = failure;
                else runtimeFailure.addSuppressed(failure);
            } catch (Error failure) {
                if (errorFailure == null) errorFailure = failure;
                else errorFailure.addSuppressed(failure);
            }
        }
        if (errorFailure != null) {
            if (runtimeFailure != null) errorFailure.addSuppressed(runtimeFailure);
            throw errorFailure;
        }
        if (runtimeFailure != null) throw runtimeFailure;
    }

    private void retireLocked(Generation<T> generation) {
        if (generation != null) {
            generation.retired = true;
            retiredGenerations.add(generation);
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
        synchronized (lock) {
            if (!generation.retired || generation.leases != 0
                    || generation.disposalState != DisposalState.PENDING) {
                return;
            }
            generation.disposalState = DisposalState.SCHEDULED;
        }

        Runnable disposal = () -> {
            synchronized (lock) {
                if (generation.disposalState != DisposalState.SCHEDULED) {
                    return;
                }
                generation.disposalState = DisposalState.DISPOSING;
            }
            try {
                closeValue(generation);
            } catch (RuntimeException | Error failure) {
                synchronized (lock) {
                    generation.disposalState = DisposalState.FAILED;
                }
                throw failure;
            }
            synchronized (lock) {
                generation.disposalState = DisposalState.DISPOSED;
                retiredGenerations.remove(generation);
            }
        };

        try {
            disposalDispatcher.accept(disposal);
        } catch (RuntimeException | Error dispatchFailure) {
            synchronized (lock) {
                // If the task has not started, the dispatcher rejected it and a
                // later close() may safely retry. Once started, ownership stays
                // terminal even if the underlying close operation failed.
                if (generation.disposalState == DisposalState.SCHEDULED) {
                    generation.disposalState = DisposalState.PENDING;
                }
            }
            throw dispatchFailure;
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

    private enum DisposalState {
        PENDING,
        SCHEDULED,
        DISPOSING,
        DISPOSED,
        FAILED
    }

    private static final class Generation<T extends AutoCloseable> {
        private final long id;
        private final T value;
        private int leases;
        private boolean retired;
        private DisposalState disposalState = DisposalState.PENDING;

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
