package dev.chunkover.shandy.api;

/**
 * Describes a render-pass attachment profile understood by Shandy's Minecraft
 * adapters.
 *
 * <p>Standard profiles map to Minecraft's standard layouts. {@link
 * #FULLSCREEN_COLOR} is Shandy's explicit off-screen post-process contract:
 * one RGBA8_UNORM color attachment, matching the fullscreen-triangle executor.
 * It is not interchangeable with an arbitrary live main-target layout.</p>
 */
public enum RenderPassProfile {
    /** Minecraft's standard color-only layout. */
    COLOR_ONLY,
    /** Minecraft's standard color-plus-depth layout. */
    COLOR_DEPTH,
    /** Minecraft's standard depth-only layout. */
    DEPTH_ONLY,
    /** Shandy off-screen fullscreen pass with one RGBA8_UNORM color attachment. */
    FULLSCREEN_COLOR,
    /** Shandy off-screen fullscreen pass with one RGBA16_FLOAT color attachment. */
    FULLSCREEN_COLOR_RGBA16F,
    /** Shandy graph pass with RGBA8_UNORM color and D32_FLOAT depth attachments. */
    FULLSCREEN_COLOR_DEPTH,
    /** Shandy graph pass with RGBA16_FLOAT color and D32_FLOAT depth attachments. */
    FULLSCREEN_COLOR_RGBA16F_DEPTH
}
