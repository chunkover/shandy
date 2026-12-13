package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;

import java.util.Optional;

/**
 * Resolves Shandy-owned shader text without exposing loader resource APIs.
 *
 * <p>Implementations return source text only; compilation, reflection, GPU
 * object creation, and render-thread scheduling belong to later runtime
 * layers. Missing resources are represented by {@link Optional#empty()}.</p>
 */
@FunctionalInterface
public interface ShaderSource {
    Optional<String> find(ShaderResourceId id, ShaderStage stage);

    /**
     * Resolves a reusable GLSL include by its resource identifier.
     *
     * <p>The default implementation has no includes. Platform adapters may
     * translate these strings into Minecraft's native cached include objects;
     * those native objects have a separate explicit lifetime.</p>
     */
    default Optional<String> findInclude(ShaderResourceId id) {
        return Optional.empty();
    }
}
