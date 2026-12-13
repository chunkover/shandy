package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;

import java.util.Optional;

/**
 * Resolves Shandy-owned shader text without exposing loader resource APIs.
 *
 * <p>Implementations must return source text only; compilation, reflection,
 * GPU object creation, and render-thread scheduling belong to later runtime
 * layers. A missing resource is represented by {@link Optional#empty()}.</p>
 */
@FunctionalInterface
public interface ShaderSource {
    Optional<String> find(ShaderResourceId id, ShaderStage stage);
}
