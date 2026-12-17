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
    IMPORTED_COLOR_TARGETS,

    /** The backend can dispatch compute workloads. */
    COMPUTE_PASSES,

    /** The backend can allocate and bind shader storage resources. */
    STORAGE_RESOURCES,

    /** The backend can allocate native buffers with shader-storage usage. */
    STORAGE_BUFFER_RESOURCES,

    /** The backend can bind allocated storage buffers to graphics shader stages. */
    STORAGE_BUFFER_BINDINGS,

    /** The backend can bind more than one color attachment in a render pass. */
    MULTIPLE_COLOR_ATTACHMENTS,

    /** The backend can allocate and bind GPU buffers as graph resources. */
    BUFFER_RESOURCES
}
