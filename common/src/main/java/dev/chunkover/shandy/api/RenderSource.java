package dev.chunkover.shandy.api;

/**
 * Describes the logical input that a render pipeline consumes.
 *
 * <p>These values are backend-neutral. A platform adapter decides how a
 * logical source maps to Minecraft's rendering pipeline.</p>
 */
public enum RenderSource {
    WORLD,
    HUD,
    SCREEN,
    ENTITY,
    BLOCK,
    TEXTURE
}
