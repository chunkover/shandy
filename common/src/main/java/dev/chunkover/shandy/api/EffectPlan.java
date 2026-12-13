package dev.chunkover.shandy.api;

import java.util.List;
import java.util.Objects;

/**
 * Immutable, fully resolved effect sequence for a declarative render pipeline.
 *
 * <p>Every effect has a known bundled shader program. This is still a
 * preparation artifact, not a GPU execution plan: it does not compile programs,
 * allocate targets, bind samplers, or submit commands.</p>
 */
public record EffectPlan(
        RenderSource source,
        List<ResolvedEffect> effects,
        RenderTarget target
) {
    public EffectPlan {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(effects, "effects");
        Objects.requireNonNull(target, "target");
        effects = List.copyOf(effects);
        if (effects.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Resolved effects must not contain null");
        }
    }

    /** One effect descriptor paired with its known bundled shader program. */
    public record ResolvedEffect(RenderEffect effect, ShaderResourceId program) {
        public ResolvedEffect {
            Objects.requireNonNull(effect, "effect");
            Objects.requireNonNull(program, "program");
        }
    }
}
