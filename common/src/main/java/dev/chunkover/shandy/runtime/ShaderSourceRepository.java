package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Publishes immutable shader-source generations and retires them only after
 * all compilation users release their leases.
 *
 * <p>Adapters that attach generation-scoped native resources (for example,
 * shaderc include-result allocations) must publish with a disposer and use
 * {@link #acquire()} for every operation that can touch those resources.
 * Replacing a generation prevents new leases on the old one, but existing
 * leases remain valid until closed.</p>
 */
public final class ShaderSourceRepository implements AutoCloseable {
    private Entry current = new Entry(new Snapshot(0L, ShaderSourceMap.builder().build()), () -> { });
    private boolean closed;

    /** Returns the currently published immutable snapshot without acquiring a lease. */
    public synchronized Snapshot snapshot() {
        ensureOpen();
        return current.snapshot;
    }

    /**
     * Acquires a scoped lease on the current generation.
     *
     * <p>Use this instead of {@link #snapshot()} whenever snapshot access can
     * reach generation-owned native resources. The lease must be closed after
     * compilation has completely stopped using the source provider.</p>
     */
    public synchronized SnapshotLease acquire() {
        ensureOpen();
        current.leases++;
        return new SnapshotLease(current);
    }

    /**
     * Publishes a fully prepared source map. The previous generation is
     * retired immediately and disposed once its final lease closes.
     */
    public Snapshot publish(ShaderSourceMap sourceMap) {
        return publish(sourceMap, () -> { });
    }

    /**
     * Publishes a source map with a generation-specific disposer.
     *
     * <p>The disposer is called exactly once after publication has retired
     * this generation and its lease count reaches zero. If the generation has
     * no active leases, disposal happens as part of this call. A disposer
     * should release only resources owned by that generation.</p>
     */
    public Snapshot publish(ShaderSourceMap sourceMap, Runnable disposer) {
        Objects.requireNonNull(sourceMap, "sourceMap");
        Objects.requireNonNull(disposer, "disposer");

        Runnable disposePrevious;
        Snapshot next;
        synchronized (this) {
            ensureOpen();
            long nextGeneration = Math.incrementExact(current.snapshot.generation());
            next = new Snapshot(nextGeneration, sourceMap);
            Entry previous = current;
            current = new Entry(next, disposer);
            previous.retired = true;
            disposePrevious = collectDisposer(previous);
        }
        runDisposer(disposePrevious);
        return next;
    }

    /**
     * Retires the current generation. Outstanding leases remain usable and
     * trigger disposal when released. Repeated calls are safe.
     */
    @Override
    public void close() {
        Runnable disposer;
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            current.retired = true;
            disposer = collectDisposer(current);
        }
        runDisposer(disposer);
    }

    private void release(Entry entry) {
        Runnable disposer;
        synchronized (this) {
            if (entry.leases <= 0) {
                throw new IllegalStateException("Shader source snapshot lease count underflow");
            }
            entry.leases--;
            disposer = collectDisposer(entry);
        }
        runDisposer(disposer);
    }

    private static Runnable collectDisposer(Entry entry) {
        if (entry.retired && entry.leases == 0 && !entry.disposed) {
            entry.disposed = true;
            return entry.disposer;
        }
        return null;
    }

    private static void runDisposer(Runnable disposer) {
        if (disposer != null) {
            disposer.run();
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Shader source repository is closed");
        }
    }

    /** Immutable view that remains stable after later publications. */
    public record Snapshot(long generation, ShaderSourceMap sources) implements ShaderSource {
        public Snapshot {
            if (generation < 0) {
                throw new IllegalArgumentException("generation must not be negative");
            }
            Objects.requireNonNull(sources, "sources");
        }

        @Override
        public Optional<String> find(ShaderResourceId id, ShaderStage stage) {
            return sources.find(id, stage);
        }

        @Override
        public Optional<String> findInclude(ShaderResourceId id) {
            return sources.findInclude(id);
        }
    }

    /** Scoped ownership of one immutable source generation. */
    public final class SnapshotLease implements AutoCloseable {
        private final Entry entry;
        private final AtomicBoolean leaseClosed = new AtomicBoolean();

        private SnapshotLease(Entry entry) {
            this.entry = entry;
        }

        public Snapshot snapshot() {
            if (leaseClosed.get()) {
                throw new IllegalStateException("Shader source snapshot lease is closed");
            }
            return entry.snapshot;
        }

        public boolean isClosed() {
            return leaseClosed.get();
        }

        @Override
        public void close() {
            if (leaseClosed.compareAndSet(false, true)) {
                release(entry);
            }
        }
    }

    private static final class Entry {
        private final Snapshot snapshot;
        private final Runnable disposer;
        private int leases;
        private boolean retired;
        private boolean disposed;

        private Entry(Snapshot snapshot, Runnable disposer) {
            this.snapshot = snapshot;
            this.disposer = disposer;
        }
    }
}
