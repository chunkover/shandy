package dev.chunkover.shandy.api;

import java.util.Objects;
import java.util.Set;

/**
 * Loader-neutral description of a GPU buffer allocation.
 *
 * <p>Sizes and alignments are expressed in bytes. This descriptor deliberately
 * contains no native buffer handle or API-specific usage flags.</p>
 */
public record BufferResourceDescriptor(
        String id,
        long byteSize,
        int alignment,
        Set<Usage> usages,
        Lifetime lifetime
) {
    public BufferResourceDescriptor {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(usages, "usages");
        Objects.requireNonNull(lifetime, "lifetime");
        if (!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
            throw new IllegalArgumentException("Buffer id must be namespaced: " + id);
        }
        if (byteSize <= 0) throw new IllegalArgumentException("Buffer byteSize must be positive");
        if (alignment <= 0 || (alignment & (alignment - 1)) != 0) {
            throw new IllegalArgumentException("Buffer alignment must be a positive power of two");
        }
        if (byteSize % alignment != 0) {
            throw new IllegalArgumentException("Buffer byteSize must be a multiple of its alignment");
        }
        usages = Set.copyOf(usages);
        if (usages.isEmpty()) throw new IllegalArgumentException("A buffer must declare at least one usage");
    }

    public enum Usage {
        UNIFORM,
        STORAGE,
        VERTEX,
        INDEX,
        INDIRECT,
        COPY_SOURCE,
        COPY_DESTINATION
    }

    public enum Lifetime {
        TRANSIENT,
        PERSISTENT,
        EXPORTED
    }
}
