package dev.chunkover.shandy.api;

import java.util.ArrayList;
import java.util.Objects;
import java.util.Optional;
import dev.chunkover.shandy.Shandy;

/**
 * Resolves declarative render pipelines against Shandy's built-in shader
 * catalog without allocating graphics resources.
 */
public final class EffectPlans {
    private EffectPlans() {
    }

    /**
     * Resolves every effect in order. No partial plan is returned if any effect
     * lacks a bundled shader binding.
     */
    public static EffectResolution resolve(RenderPipeline pipeline) {
        Objects.requireNonNull(pipeline, "pipeline");
        var resolved = new ArrayList<EffectPlan.ResolvedEffect>();
        var unsupported = new ArrayList<String>();

        for (RenderEffect effect : pipeline.effects()) {
            Optional<EffectDefinition> definition = Shandy.findEffect(effect.id());
            if (definition.isPresent()) {
                EffectDefinition executable = definition.orElseThrow();
                try {
                    resolved.add(new EffectPlan.ResolvedEffect(
                            effect, executable.program(), executable.pack(effect)));
                } catch (IllegalArgumentException invalidParameters) {
                    unsupported.add(effect.id());
                }
            } else {
                unsupported.add(effect.id());
            }
        }

        if (!unsupported.isEmpty()) {
            return new EffectResolution(Optional.empty(), unsupported);
        }
        return new EffectResolution(
                Optional.of(new EffectPlan(pipeline.source(), resolved, pipeline.target())),
                java.util.List.of()
        );
    }
}
