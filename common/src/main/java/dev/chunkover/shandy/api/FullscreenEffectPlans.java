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
     * Resolves a plan only when it contains exactly one supported world effect
     * whose output is the screen. Multi-pass chains require ping-pong targets
     * and are deliberately rejected until that resource model is implemented.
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
