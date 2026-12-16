package dev.chunkover.shandy.runtime;

import java.nio.ByteBuffer;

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

    ResourceHandle registerResource(String id, ResourceOwner owner, ResourceLifetime lifetime,
                                    Object value, Runnable destroyer);

    ResourceLease<Object> acquireResource(ResourceHandle handle);

    boolean unregisterResource(ResourceHandle handle);

    void invalidateResources();

    int registeredResourceCount();

    TransientResourceAllocator.AllocationSet<Object> allocateTransientResources(
            dev.chunkover.shandy.api.TransientResourcePlanner.Plan plan,
            TransientResourceAllocator.ResourceFactory<Object> factory);

    /** Uploads bytes to a backend-owned buffer; the handle must belong to this backend. */
    void writeBuffer(ResourceHandle handle, long offset, ByteBuffer data);

    /** Copies a bounded range between two buffers owned by this backend. */
    void copyBuffer(ResourceHandle source, long sourceOffset, ResourceHandle destination,
                    long destinationOffset, long length);

    /** Creates a backend-owned buffer after validating BUFFER/STORAGE capabilities. */
    BufferResourceAllocator.Allocation<Object> allocateBufferResource(
            dev.chunkover.shandy.api.BufferResourceDescriptor descriptor,
            BufferResourceAllocator.ResourceFactory<Object> factory);

    @Override
    void close();
}
