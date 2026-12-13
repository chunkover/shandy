package dev.chunkover.shandy.runtime;

/**
 * Loader-specific implementation of Shandy's runtime rendering boundary.
 *
 * <p>This interface deliberately exposes no Minecraft, Fabric, NeoForge,
 * RenderPearl, or graphics-driver types. Platform implementations translate
 * between this contract and the exact runtime APIs they support.</p>
 */
public interface RenderBackend extends AutoCloseable {
    BackendState state();

    BackendCapabilities capabilities();

    RenderThreadExecutor renderThreadExecutor();

    /**
     * Stops accepting work and releases resources owned by this backend.
     * Implementations must make repeated calls safe.
     */
    @Override
    void close();
}
