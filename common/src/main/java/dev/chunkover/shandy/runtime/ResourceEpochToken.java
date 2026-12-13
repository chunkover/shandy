package dev.chunkover.shandy.runtime;

/**
 * Immutable snapshot identifying one generation of a resource owner.
 *
 * <p>Tokens from an earlier generation become stale after invalidation.</p>
 */
public record ResourceEpochToken(long generation) {
    public ResourceEpochToken {
        if (generation < 0) {
            throw new IllegalArgumentException("Resource generation must not be negative");
        }
    }
}
