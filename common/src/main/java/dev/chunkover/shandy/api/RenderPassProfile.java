package dev.chunkover.shandy.api;

/**
 * Describes a standard Minecraft render-pass attachment profile.
 *
 * <p>This is a compatibility profile, not a promise that a particular live
 * target uses these formats. A backend must select a profile matching the
 * actual render pass it is compiling for.</p>
 */
public enum RenderPassProfile {
    COLOR_ONLY,
    COLOR_DEPTH,
    DEPTH_ONLY
}
