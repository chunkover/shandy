package dev.chunkover.shandy.runtime;\n\nimport java.nio.ByteBuffer;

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

    /** Registers a resource in this backend's epoch-scoped registry. */
    ResourceHandle registerResource(
            String id,
            ResourceOwner owner,
            ResourceLifetime lifetime,
            Object value,
            Runnable destroyer
    );

    /** Acquires a lease for a resource registered by this backend. */
    ResourceLease<Object> acquireResource(ResourceHandle handle);

    /** Retires one resource without invalidating unrelated handles. */
    boolean unregisterResource(ResourceHandle handle);

    /** Invalidates all current resource handles; must run on the render thread. */
    void invalidateResources();

    /** Number of resources currently registered with this backend. */
    int registeredResourceCount();

    /**
     * Materializes a validated transient graph allocation plan on the render
     * thread using this backend's epoch-scoped resource registry.
     */
    TransientResourceAllocator.AllocationSet<Object> allocateTransientResources(
            dev.chunkover.shandy.api.TransientResourcePlanner.Plan plan,
            TransientResourceAllocator.ResourceFactory<Object> factory
    );

    /** Uploads bytes to a backend-owned buffer; the handle must belong to this backend. */\n    void writeBuffer(ResourceHandle handle, long offset, ByteBuffer data);\n\n    /** Copies a bounded range between two buffers owned by this backend. */\n    void copyBuffer(ResourceHandle source, long sourceOffset, ResourceHandle destination,\n                    long destinationOffset, long length);\n\n    /** Creates a backend-owned buffer after validating STORAGE/BUFFER capabilities. */
    BufferResourceAllocator.Allocation<Object> allocateBufferResource(
            dev.chunkover.shandy.api.BufferResourceDescriptor descriptor,
            BufferResourceAllocator.ResourceFactory<Object> factory
    );


    /**
     * Stops accepting work and releases resources owned by this backend.
     * Implementations must make repeated calls safe.
     */
    @Override
    void close();
}
