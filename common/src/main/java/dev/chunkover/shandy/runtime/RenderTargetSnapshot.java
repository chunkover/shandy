package dev.chunkover.shandy.runtime;

import java.util.Objects;
import java.util.Optional;

/**
 * Frame-scoped view of a Minecraft-owned color target.
 *
 * <p>The view is borrowed from the active renderer and is valid only for the
 * duration of the platform callback that delivered this snapshot. Consumers
 * must not retain it, close it, or schedule GPU work that uses it after the
 * callback returns.</p>
 *
 * @param frameIndex monotonically increasing frame index within one adapter session
 * @param width      color target width in pixels
 * @param height     color target height in pixels
 * @param colorView  borrowed platform GPU color texture view
 * @param depthView  optional borrowed platform GPU depth texture view
 * @param <T>        platform-specific texture-view type
 */
public record RenderTargetSnapshot<T>(
        long frameIndex,
        int width,
        int height,
        T colorView,
        Optional<T> depthView
) {
    public RenderTargetSnapshot(long frameIndex, int width, int height, T colorView) {
        this(frameIndex, width, height, colorView, Optional.empty());
    }

    public RenderTargetSnapshot {
        if (frameIndex < 0) {
            throw new IllegalArgumentException("frameIndex must not be negative");
        }
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Render target dimensions must be positive");
        }
        Objects.requireNonNull(colorView, "colorView");
        depthView = Objects.requireNonNull(depthView, "depthView");
    }
}
