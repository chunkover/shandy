package dev.chunkover.shandy.api;

import java.util.Objects;

/**
 * A single-effect fullscreen execution request that matches the currently
 * available scene-to-intermediate-to-screen adapter contract.
 *
 * <p>The effect pass writes to Shandy's intermediate RGBA8 target. The
 * composite pass copies that result to Minecraft's main color target.</p>
 */
public record FullscreenEffectPlan(
        RenderSource source,
        EffectPlan.ResolvedEffect effect,
        ShaderResourceId compositeProgram,
        RenderTarget target
) {
    public FullscreenEffectPlan {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(effect, "effect");
        Objects.requireNonNull(compositeProgram, "compositeProgram");
        Objects.requireNonNull(target, "target");
    }
}
