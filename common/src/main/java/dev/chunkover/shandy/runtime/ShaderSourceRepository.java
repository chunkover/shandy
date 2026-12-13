package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Atomically publishes immutable shader-source snapshots across resource reloads.
 *
 * <p>A compilation should capture one {@link Snapshot} and use it for every
 * stage and include lookup. A later reload can publish a new snapshot without
 * changing the source view already captured by an in-flight compilation.</p>
 */
public final class ShaderSourceRepository {
    private final AtomicReference<Snapshot> current = new AtomicReference<>(
            new Snapshot(0L, ShaderSourceMap.builder().build())
    );

    /** Returns the currently published immutable snapshot. */
    public Snapshot snapshot() {
        return current.get();
    }

    /**
     * Publishes a fully prepared source map and returns its new generation.
     *
     * <p>Call this only after all resources for the reload have been read and
     * validated. Failed preparation must leave the current snapshot untouched.</p>
     */
    public Snapshot publish(ShaderSourceMap sourceMap) {
        Objects.requireNonNull(sourceMap, "sourceMap");
        while (true) {
            Snapshot previous = current.get();
            long nextGeneration = Math.incrementExact(previous.generation());
            Snapshot next = new Snapshot(nextGeneration, sourceMap);
            if (current.compareAndSet(previous, next)) {
                return next;
            }
        }
    }

    /** Immutable view that remains stable even after a later publication. */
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
}
