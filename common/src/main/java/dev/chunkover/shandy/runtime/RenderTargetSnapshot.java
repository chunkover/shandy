package dev.chunkover.shandy.runtime;

import java.util.Objects;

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
 * @param colorView  borrowed platform GPU texture view
 * @param <T>        platform-specific texture-view type
 */
public record RenderTargetSnapshot<T>(
        long frameIndex,
        int width,
        int height,
        T colorView
) {
    public RenderTargetSnapshot {
        if (frameIndex < 0) {
            throw new IllegalArgumentException("frameIndex must not be negative");
        }
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Render target dimensions must be positive");
        }
        Objects.requireNonNull(colorView, "colorView");
    }
}
