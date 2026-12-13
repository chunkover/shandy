package dev.chunkover.shandy.runtime;

/**
 * Optional rendering features reported by a runtime backend.
 *
 * <p>Capabilities describe verified runtime support, not what a graphics API
 * or loader might theoretically provide.</p>
 */
public enum RenderCapability {
    /** The backend can execute a Shandy-owned render pass. */
    CUSTOM_RENDER_PASSES,

    /** The backend can allocate and use off-screen render targets. */
    OFFSCREEN_RENDER_TARGETS,

    /** A supported render stage exposes a sampleable depth input. */
    DEPTH_INPUT,

    /** The backend can create multisampled render targets. */
    MULTISAMPLE_TARGETS,

    /** The backend can import a Minecraft-owned color target safely. */
    IMPORTED_COLOR_TARGETS
}
