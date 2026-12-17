package dev.chunkover.shandy.runtime;

import java.nio.ByteBuffer;
import java.util.Objects;

/**
 * Base implementation for lifecycle-managed loader backends.
 *
 * <p>All backend lifecycle operations are render-thread confined. The resource
 * registry is shared by the backend and routes destruction to the render
 * thread. Resource handles are invalidated after platform shutdown; outstanding
 * leases defer destruction until their final close.</p>
 */
public abstract class AbstractRenderBackend implements RenderBackend {
    private static final System.Logger LOGGER = System.getLogger(AbstractRenderBackend.class.getName());
    private final BackendLifecycle lifecycle = new BackendLifecycle();
    private final BackendCapabilities capabilities;
    private final RenderThreadExecutor renderThreadExecutor;
    private final ResourceRegistry<Object> resources;

    protected AbstractRenderBackend(
            BackendCapabilities capabilities,
            RenderThreadExecutor renderThreadExecutor
    ) {
        this.capabilities = Objects.requireNonNull(capabilities, "capabilities");
        this.renderThreadExecutor =
                Objects.requireNonNull(renderThreadExecutor, "renderThreadExecutor");
        this.resources = new ResourceRegistry<>(task -> {
            if (this.renderThreadExecutor.isRenderThread()) {
                task.run();
            } else {
                // Off-thread destruction is asynchronous. The executor owns
                // reporting failures that occur after the task is enqueued.
                this.renderThreadExecutor.submit(task).whenComplete((ignored, failure) -> {
                    if (failure != null) {
                        LOGGER.log(System.Logger.Level.ERROR,
                                "Asynchronous resource destruction failed", failure);
                    }
                });
            }
        });
    }

    /**
     * Initializes platform registrations and resources.
     *
     * <p>If this method fails, {@link #close()} will still invoke
     * {@link #onShutdown()} and invalidate registered resources.</p>
     */
    protected abstract void onInitialize() throws Exception;

    /**
     * Releases platform registrations acquired by {@link #onInitialize()}.
     * Must tolerate partial initialization and should be safe to retry.
     */
    protected abstract void onShutdown() throws Exception;

    /** Initializes this backend on the rendering thread. */
    public final void initialize() {
        renderThreadExecutor.assertRenderThread();
        lifecycle.transitionTo(BackendState.INITIALIZING);

        try {
            onInitialize();
            lifecycle.transitionTo(BackendState.READY);
        } catch (Throwable failure) {
            lifecycle.transitionTo(BackendState.FAILED);
            throw propagate("Backend initialization failed", failure);
        }
    }

    @Override
    public final BackendState state() {
        return lifecycle.state();
    }

    @Override
    public final BackendCapabilities capabilities() {
        return capabilities;
    }

    @Override
    public final RenderThreadExecutor renderThreadExecutor() {
        return renderThreadExecutor;
    }

    @Override
    public final ResourceHandle registerResource(
            String id,
            ResourceOwner owner,
            ResourceLifetime lifetime,
            Object value,
            Runnable destroyer
    ) {
        renderThreadExecutor.assertRenderThread();
        return resources.register(id, owner, lifetime, value, destroyer);
    }

    @Override
    public final ResourceLease<Object> acquireResource(ResourceHandle handle) {
        return resources.acquire(handle);
    }

    @Override
    public final boolean unregisterResource(ResourceHandle handle) {
        renderThreadExecutor.assertRenderThread();
        return resources.unregister(handle);
    }

    @Override
    public final void invalidateResources() {
        renderThreadExecutor.assertRenderThread();
        resources.invalidate();
    }

    @Override
    public final int registeredResourceCount() {
        return resources.registeredCount();
    }

    @Override
    public final TransientResourceAllocator.AllocationSet<Object> allocateTransientResources(
            dev.chunkover.shandy.api.TransientResourcePlanner.Plan plan,
            TransientResourceAllocator.ResourceFactory<Object> factory
    ) {
        renderThreadExecutor.assertRenderThread();
        if (lifecycle.state() != BackendState.READY) {
            throw new IllegalStateException("Transient resources can only be allocated by a ready backend");
        }
        return TransientResourceAllocator.allocate(plan, resources, factory);
    }

    @Override
    public final void writeBuffer(ResourceHandle handle, long offset, ByteBuffer data) {
        renderThreadExecutor.assertRenderThread();
        requireReadyBufferBackend();
        Objects.requireNonNull(data, "data");
        try (ResourceLease<Object> lease = resources.acquire(Objects.requireNonNull(handle, "handle"))) {
            BufferResourceAccess buffer = requireBufferAccess(lease.value());
            requireBufferRange(offset, data.remaining(), buffer.size());
            buffer.write(offset, data);
        }
    }

    @Override
    public final void copyBuffer(ResourceHandle source, long sourceOffset, ResourceHandle destination,
                                 long destinationOffset, long length) {
        renderThreadExecutor.assertRenderThread();
        requireReadyBufferBackend();
        if (Objects.requireNonNull(source, "source").equals(
                Objects.requireNonNull(destination, "destination"))) {
            throw new IllegalArgumentException("Buffer copy source and destination must be distinct resources");
        }
        try (ResourceLease<Object> sourceLease =
                     resources.acquire(Objects.requireNonNull(source, "source"))) {
            try (ResourceLease<Object> destinationLease =
                         resources.acquire(Objects.requireNonNull(destination, "destination"))) {
                BufferResourceAccess sourceBuffer = requireBufferAccess(sourceLease.value());
                BufferResourceAccess destinationBuffer = requireBufferAccess(destinationLease.value());
                requireBufferRange(sourceOffset, length, sourceBuffer.size());
                requireBufferRange(destinationOffset, length, destinationBuffer.size());
                sourceBuffer.copyTo(sourceOffset, destinationBuffer, destinationOffset, length);
            }
        }
    }

    private void requireReadyBufferBackend() {
        if (lifecycle.state() != BackendState.READY) {
            throw new IllegalStateException("Buffer operations require a ready backend");
        }
        if (!capabilities.supports(RenderCapability.BUFFER_RESOURCES)) {
            throw new UnsupportedOperationException("Backend does not support GPU buffer resources");
        }
    }

    private static void requireBufferRange(long offset, long length, long capacity) {
        if (offset < 0 || length < 0 || offset > capacity || length > capacity - offset) {
            throw new IllegalArgumentException("Buffer range " + offset + "+" + length
                    + " exceeds capacity " + capacity);
        }
    }

    private static BufferResourceAccess requireBufferAccess(Object value) {
        if (value instanceof BufferResourceAccess access) return access;
        throw new IllegalArgumentException("Resource handle does not refer to a Shandy GPU buffer");
    }

    @Override
    public final BufferResourceAllocator.Allocation<Object> allocateBufferResource(
            dev.chunkover.shandy.api.BufferResourceDescriptor descriptor,
            BufferResourceAllocator.ResourceFactory<Object> factory
    ) {
        renderThreadExecutor.assertRenderThread();
        if (lifecycle.state() != BackendState.READY) {
            throw new IllegalStateException("Buffers can only be allocated by a ready backend");
        }
        if (!capabilities.supports(RenderCapability.BUFFER_RESOURCES)) {
            throw new UnsupportedOperationException("Backend does not support GPU buffer resources");
        }
        if (descriptor.usages().contains(
                dev.chunkover.shandy.api.BufferResourceDescriptor.Usage.STORAGE)
                && !capabilities.supports(RenderCapability.STORAGE_BUFFER_RESOURCES)) {
            throw new UnsupportedOperationException("Backend does not support storage buffers");
        }
        return BufferResourceAllocator.allocate(descriptor, resources, factory);
    }

    /**
     * Shuts down platform registrations and invalidates resource handles.
     *
     * <p>Both cleanup phases are attempted even if one fails. A failure leaves
     * the backend in FAILED so a later close call can retry platform cleanup.
     * The resource registry itself remains reusable for a later initialization.</p>
     */
    @Override
    public final void close() {
        renderThreadExecutor.assertRenderThread();
        if (lifecycle.state() == BackendState.UNINITIALIZED) {
            return;
        }

        lifecycle.transitionTo(BackendState.SHUTTING_DOWN);
        Throwable failure = null;
        try {
            onShutdown();
        } catch (Throwable shutdownFailure) {
            failure = shutdownFailure;
        }

        try {
            resources.invalidate();
        } catch (Throwable resourceFailure) {
            if (failure == null) {
                failure = resourceFailure;
            } else {
                failure.addSuppressed(resourceFailure);
            }
        }

        if (failure != null) {
            lifecycle.transitionTo(BackendState.FAILED);
            throw propagate("Backend shutdown failed", failure);
        }
        lifecycle.transitionTo(BackendState.UNINITIALIZED);
    }

    private static RuntimeException propagate(String message, Throwable failure) {
        if (failure instanceof Error error) {
            throw error;
        }
        if (failure instanceof RuntimeException runtimeException) {
            return runtimeException;
        }
        return new IllegalStateException(message, failure);
    }
}
