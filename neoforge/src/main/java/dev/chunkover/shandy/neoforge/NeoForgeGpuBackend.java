package dev.chunkover.shandy.neoforge;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.chunkover.shandy.Shandy;
import dev.chunkover.shandy.api.TransientResourcePlanner;
import dev.chunkover.shandy.runtime.TransientResourceAllocator;
import dev.chunkover.shandy.runtime.AbstractRenderBackend;
import dev.chunkover.shandy.runtime.BackendCapabilities;
import dev.chunkover.shandy.runtime.BackendState;
import dev.chunkover.shandy.runtime.RenderCapability;
import dev.chunkover.shandy.runtime.ResourceHandle;
import dev.chunkover.shandy.runtime.ResourceLifetime;
import dev.chunkover.shandy.runtime.ResourceOwner;
import net.minecraft.client.Minecraft;
import org.joml.Vector4f;

import java.util.Optional;

/**
 * First concrete NeoForge GPU backend.
 *
 * <p>Its initial proof-of-life allocates a tiny Shandy-owned color texture and
 * clears it through Minecraft's RenderPearl command API. This deliberately
 * validates allocation, pass creation, submission, and destruction without
 * modifying the visible game framebuffer.</p>
 */
final class NeoForgeGpuBackend extends AbstractRenderBackend {
    private static final RenderPassLayout PROBE_LAYOUT =
            RenderPassLayout.simple("Shandy NeoForge Probe", GpuFormat.RGBA8_UNORM, 1);

    private GpuDevice device;
    private boolean probeExecuted;
    private boolean probeFailed;

    private static BackendCapabilities initialCapabilities() {
        BackendCapabilities base = BackendCapabilities.of(
                RenderCapability.CUSTOM_RENDER_PASSES,
                RenderCapability.OFFSCREEN_RENDER_TARGETS,
                RenderCapability.BUFFER_RESOURCES
        );
        return NeoForgeVulkanDeviceAccess.activeDevice().isPresent()
                ? BackendCapabilities.of(
                        RenderCapability.CUSTOM_RENDER_PASSES,
                        RenderCapability.OFFSCREEN_RENDER_TARGETS,
                        RenderCapability.BUFFER_RESOURCES,
                        RenderCapability.STORAGE_BUFFER_RESOURCES,
                        RenderCapability.STORAGE_BUFFER_BINDINGS
                )
                : base;
    }

    NeoForgeGpuBackend() {
        super(initialCapabilities(),
                new NeoForgeRenderThreadExecutor(Minecraft.getInstance())
        );
    }

    @Override
    protected void onInitialize() {
        RenderSystem.assertOnRenderThread();
        device = RenderSystem.getDevice();
    }

    @Override
    protected void onShutdown() {
        RenderSystem.assertOnRenderThread();
        device = null;
        probeExecuted = false;
        probeFailed = false;
    }

    /**
     * Allocates native textures for a validated transient graph plan.
     * The returned set is lease-aware and must be closed after graph execution.
     */
    TransientResourceAllocator.AllocationSet<Object> allocateGraphResources(
            TransientResourcePlanner.Plan plan
    ) {
        renderThreadExecutor().assertRenderThread();
        RenderSystem.assertOnRenderThread();
        if (state() != BackendState.READY || device == null) {
            throw new IllegalStateException("GPU backend must be ready before allocating graph resources");
        }
        return allocateTransientResources(plan, new TransientResourceAllocator.ResourceFactory<>() {
            @Override
            public Object create(dev.chunkover.shandy.api.RenderResourceDescriptor descriptor) {
                return MinecraftTransientTexture.create(device, descriptor);
            }

            @Override
            public void destroy(Object resource) {
                ((MinecraftTransientTexture) resource).close();
            }
        });
    }

    /** Creates a native RenderPearl buffer through the common lease-aware allocator. */
    dev.chunkover.shandy.runtime.BufferResourceAllocator.Allocation<Object> allocateNativeBuffer(
            dev.chunkover.shandy.api.BufferResourceDescriptor descriptor
    ) {
        renderThreadExecutor().assertRenderThread();
        RenderSystem.assertOnRenderThread();
        if (state() != BackendState.READY || device == null) {
            throw new IllegalStateException("GPU backend must be ready before allocating buffers");
        }
        return allocateBufferResource(descriptor,
                new dev.chunkover.shandy.runtime.BufferResourceAllocator.ResourceFactory<>() {
                    @Override
                    public Object create(dev.chunkover.shandy.api.BufferResourceDescriptor requested) {
                        return MinecraftGpuBuffer.create(device, requested);
                    }

                    @Override
                    public void destroy(Object resource) {
                        ((MinecraftGpuBuffer) resource).close();
                    }
                });
    }

    void runProbeOnce() {
        try {
            renderThreadExecutor().assertRenderThread();
            RenderSystem.assertOnRenderThread();
            if (state() == BackendState.UNINITIALIZED) {
                initialize();
            }
        } catch (RuntimeException | Error failure) {
            probeFailed = true;
            logProbeFailure(failure);
            return;
        }

        if (state() != BackendState.READY || probeExecuted || probeFailed) {
            return;
        }

        GpuTexture texture = null;
        GpuTextureView view = null;
        OwnedTexture owned = null;
        ResourceHandle handle = null;
        try {
            texture = device.createTexture(
                    "Shandy NeoForge Probe",
                    GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING,
                    GpuFormat.RGBA8_UNORM,
                    1,
                    1,
                    1,
                    1
            );
            view = device.createTextureView(texture);
            owned = new OwnedTexture(texture, view);
            handle = registerResource(
                    "shandy:neoforge-probe",
                    ResourceOwner.SHANDY,
                    ResourceLifetime.TRANSIENT,
                    owned,
                    owned::close
            );

            try (var lease = acquireResource(handle)) {
                OwnedTexture target = (OwnedTexture) lease.value();
                CommandEncoder encoder = device.createCommandEncoder();
                try (RenderPass ignored = encoder.createRenderPass(
                        () -> "Shandy NeoForge clear probe",
                        PROBE_LAYOUT,
                        target.view(),
                        Optional.of(new Vector4f(0.0f, 0.0f, 0.0f, 0.0f))
                )) {
                    // Creating and closing the pass records a color clear.
                }
                encoder.submit();
            }

            unregisterResource(handle);
            handle = null;
            probeExecuted = true;
            Shandy.LOGGER.log(System.Logger.Level.INFO,
                    "NeoForge RenderPearl off-screen clear pass executed successfully");
        } catch (RuntimeException | Error failure) {
            probeFailed = true;
            try {
                if (handle != null) {
                    unregisterResource(handle);
                } else if (owned != null) {
                    owned.close();
                } else {
                    if (view != null) {
                        view.close();
                    }
                    if (texture != null) {
                        texture.close();
                    }
                }
            } catch (RuntimeException | Error cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            logProbeFailure(failure);
        }
    }

    private void logProbeFailure(Throwable failure) {
        Shandy.LOGGER.log(
                System.Logger.Level.ERROR,
                "NeoForge RenderPearl off-screen clear probe failed; disabling the probe for this client session",
                failure
        );
    }

    private record OwnedTexture(GpuTexture texture, GpuTextureView view) implements AutoCloseable {
        @Override
        public void close() {
            try {
                view.close();
            } finally {
                texture.close();
            }
        }
    }
}
