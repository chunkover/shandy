package dev.chunkover.shandy.api;

import java.util.Objects;
import java.util.Optional;

/**
 * Adapts a resolved descriptor plan to the currently implemented fullscreen
 * adapter contract. Unsupported shapes are rejected rather than approximated.
 */
public final class FullscreenEffectPlans {
    private FullscreenEffectPlans() {
    }

    /**
     * Resolves an ordered world-to-screen effect chain into a deterministic
     * ping-pong assignment. Loader adapters execute the resulting plan; this
     * method itself performs no GPU allocation or command submission.
     */
    public static Optional<FullscreenEffectChainPlan> resolveChain(EffectPlan plan) {
        Objects.requireNonNull(plan, "plan");
        if (plan.source() != RenderSource.WORLD || plan.target() != RenderTarget.SCREEN
                || plan.effects().isEmpty()) {
            return Optional.empty();
        }

        var expandedEffects = new java.util.ArrayList<EffectPlan.ResolvedEffect>();
        for (EffectPlan.ResolvedEffect effect : plan.effects()) {
            if (effect.effect().id().equals("shandy:blur")) {
                double radius = effect.parameters().data().getFloat(0);
                EffectParameterSchema passSchema = new EffectParameterSchema(java.util.List.of(
                        new EffectParameterSchema.Field("radius", 0.0, 16.0),
                        new EffectParameterSchema.Field("axis", 0.0, 1.0)));
                for (double axis : new double[] {0.0, 1.0}) {
                    EffectParameterBlock passParameters = passSchema.pack(new RenderEffect(
                            "shandy:blur", java.util.Map.of("radius", radius, "axis", axis)));
                    expandedEffects.add(new EffectPlan.ResolvedEffect(
                            effect.effect(), effect.program(), passParameters));
                }
            } else {
                expandedEffects.add(effect);
            }
        }

        var passes = new java.util.ArrayList<FullscreenEffectChainPlan.Pass>(expandedEffects.size());
        FullscreenEffectChainPlan.Input input = FullscreenEffectChainPlan.Input.SCENE;
        FullscreenEffectChainPlan.Buffer output = FullscreenEffectChainPlan.Buffer.A;
        for (EffectPlan.ResolvedEffect effect : expandedEffects) {
            passes.add(new FullscreenEffectChainPlan.Pass(effect, input, output));
            input = output == FullscreenEffectChainPlan.Buffer.A
                    ? FullscreenEffectChainPlan.Input.BUFFER_A
                    : FullscreenEffectChainPlan.Input.BUFFER_B;
            output = output == FullscreenEffectChainPlan.Buffer.A
                    ? FullscreenEffectChainPlan.Buffer.B
                    : FullscreenEffectChainPlan.Buffer.A;
        }
        FullscreenEffectChainPlan.Buffer finalBuffer = output == FullscreenEffectChainPlan.Buffer.A
                ? FullscreenEffectChainPlan.Buffer.B
                : FullscreenEffectChainPlan.Buffer.A;
        return Optional.of(new FullscreenEffectChainPlan(
                plan.source(),
                passes,
                BuiltinEffectCatalog.fullscreenCompositeProgram(),
                plan.target(),
                finalBuffer
        ));
    }

    /**
     * Resolves a plan only when it contains exactly one supported world effect
     * whose output is the screen. Multi-pass plans must use {@link #resolveChain(EffectPlan)}.
     */
    public static Optional<FullscreenEffectPlan> resolve(EffectPlan plan) {
        Objects.requireNonNull(plan, "plan");
        if (plan.source() != RenderSource.WORLD || plan.target() != RenderTarget.SCREEN
                || plan.effects().size() != 1
                || plan.effects().getFirst().effect().id().equals("shandy:blur")) {
            return Optional.empty();
        }
        return Optional.of(new FullscreenEffectPlan(
                plan.source(),
                plan.effects().getFirst(),
                BuiltinEffectCatalog.fullscreenCompositeProgram(),
                plan.target()
        ));
    }
}
