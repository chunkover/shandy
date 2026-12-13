package dev.chunkover.shandy.api;

import java.util.ArrayList;
import java.util.Objects;
import java.util.Optional;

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
            Optional<ShaderResourceId> program = BuiltinEffectCatalog.shaderProgram(effect);
            if (program.isPresent()) {
                resolved.add(new EffectPlan.ResolvedEffect(effect, program.orElseThrow()));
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
