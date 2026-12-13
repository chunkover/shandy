package dev.chunkover.shandy.api;

/**
 * Contributes immutable effect definitions to Shandy during client
 * initialization. Implementations should register only effects owned by
 * their mod namespace.
 */
@FunctionalInterface
public interface ShandyEffectProvider {
    void register(EffectRegistry registry);
}
