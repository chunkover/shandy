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

        var passes = new java.util.ArrayList<FullscreenEffectChainPlan.Pass>(plan.effects().size());
        FullscreenEffectChainPlan.Input input = FullscreenEffectChainPlan.Input.SCENE;
        FullscreenEffectChainPlan.Buffer output = FullscreenEffectChainPlan.Buffer.A;
        for (EffectPlan.ResolvedEffect effect : plan.effects()) {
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
                || plan.effects().size() != 1) {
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
