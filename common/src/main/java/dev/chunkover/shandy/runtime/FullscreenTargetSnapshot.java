package dev.chunkover.shandy.runtime;

import java.util.Objects;

/**
 * Synchronous view of a scene input and a Shandy-owned fullscreen output.
 *
 * <p>Both views are borrowed and may be used only during the callback that
 * delivered this snapshot. The scene view belongs to Minecraft; the output
 * view belongs to the loader adapter. Consumers must not retain or close
 * either view, and must not enqueue GPU work that uses them after the callback
 * returns. The adapter keeps ownership of the output texture across frames and
 * resizes it when the scene target dimensions change.</p>
 *
 * @param frameIndex frame index within one loader adapter session
 * @param width      dimensions shared by the scene and output views
 * @param height     dimensions shared by the scene and output views
 * @param sceneColorView borrowed Minecraft-owned scene color view
 * @param outputColorView borrowed Shandy-owned color attachment view
 * @param <T> platform-specific GPU texture-view type
 */
public record FullscreenTargetSnapshot<T>(
        long frameIndex,
        int width,
        int height,
        T sceneColorView,
        T outputColorView
) {
    public FullscreenTargetSnapshot {
        if (frameIndex < 0) {
            throw new IllegalArgumentException("frameIndex must not be negative");
        }
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Fullscreen target dimensions must be positive");
        }
        Objects.requireNonNull(sceneColorView, "sceneColorView");
        Objects.requireNonNull(outputColorView, "outputColorView");
        if (sceneColorView == outputColorView) {
            throw new IllegalArgumentException("Scene and output views must be distinct");
        }
    }
}
