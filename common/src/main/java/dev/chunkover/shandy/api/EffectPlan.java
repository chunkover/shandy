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

    /** One effect descriptor, bundled shader program, and immutable packed parameter block. */
    public record ResolvedEffect(RenderEffect effect, ShaderResourceId program, EffectParameterBlock parameters) {
        public ResolvedEffect {
            Objects.requireNonNull(effect, "effect");
            Objects.requireNonNull(program, "program");
            Objects.requireNonNull(parameters, "parameters");
        }

        public ResolvedEffect(RenderEffect effect, ShaderResourceId program) {
            this(effect, program, BuiltinEffectCatalog.parameterSchema(effect)
                    .orElseThrow(() -> new IllegalArgumentException("No parameter schema for " + effect.id()))
                    .pack(effect));
        }
    }
}
