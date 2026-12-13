package dev.chunkover.shandy.api;

/**
 * Contributes immutable effect definitions to Shandy during client
 * initialization.
 *
 * <p>The provider is invoked synchronously. Register effects directly on the
 * supplied registry during this call; registrations made asynchronously are
 * not part of the registration group returned by
 * {@link dev.chunkover.shandy.Shandy#registerEffects(ShandyEffectProvider)}.
 * If this method throws, registrations made during this invocation are
 * rolled back.</p>
 *
 * <p>Implementations should register only effects owned by their mod.</p>
 */
@FunctionalInterface
public interface ShandyEffectProvider {
    void register(EffectRegistry registry);
}
