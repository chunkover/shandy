package dev.chunkover.shandy.api;

import java.util.Map;
import java.util.Objects;

/**
 * Immutable, backend-neutral description of one rendering effect.
 *
 * <p>This type describes intent only; it does not compile or execute a
 * shader. Platform rendering backends will translate supported descriptors
 * into concrete render passes.</p>
 */
public record RenderEffect(String id, Map<String, Double> parameters) {
    public RenderEffect {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(parameters, "parameters");

        if (id.isBlank()) {
            throw new IllegalArgumentException("Effect id must not be blank");
        }

        parameters = Map.copyOf(parameters);
        parameters.forEach((name, value) -> {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("Parameter names must not be blank");
            }
            if (value == null || !Double.isFinite(value)) {
                throw new IllegalArgumentException("Parameter values must be finite numbers");
            }
        });
    }
}
