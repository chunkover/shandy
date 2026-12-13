package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.FullscreenEffectChainPlan;
import java.util.Objects;

/**
 * Borrowed scene input and two distinct ping-pong views for one synchronous
 * fullscreen-chain callback. The views must not be retained or closed.
 */
public record FullscreenChainTargetSnapshot<T>(
        long frameIndex, int width, int height,
        T sceneColorView, T bufferAView, T bufferBView
) {
    public FullscreenChainTargetSnapshot {
        if (frameIndex < 0 || width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Invalid fullscreen chain frame metadata");
        }
        Objects.requireNonNull(sceneColorView, "sceneColorView");
        Objects.requireNonNull(bufferAView, "bufferAView");
        Objects.requireNonNull(bufferBView, "bufferBView");
        if (sceneColorView == bufferAView || sceneColorView == bufferBView || bufferAView == bufferBView) {
            throw new IllegalArgumentException("Scene and ping-pong views must be distinct");
        }
    }

    public T input(FullscreenEffectChainPlan.Input input) {
        return switch (Objects.requireNonNull(input, "input")) {
            case SCENE -> sceneColorView;
            case BUFFER_A -> bufferAView;
            case BUFFER_B -> bufferBView;
        };
    }

    public T output(FullscreenEffectChainPlan.Buffer output) {
        return Objects.requireNonNull(output, "output") == FullscreenEffectChainPlan.Buffer.A
                ? bufferAView : bufferBView;
    }
}
