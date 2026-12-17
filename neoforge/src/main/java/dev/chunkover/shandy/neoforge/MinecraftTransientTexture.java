package dev.chunkover.shandy.neoforge;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.chunkover.shandy.api.RenderResourceDescriptor;
import dev.chunkover.shandy.runtime.VulkanStorageTextureUsage;

import java.util.Objects;

/**
 * Owns one graph allocation's RenderPearl texture and view.
 *
 * <p>The first native adapter intentionally supports single-sample sampled
 * color/depth attachments. Storage textures and multisampling are rejected
 * rather than silently mapped to an incompatible allocation.</p>
 */
final class MinecraftTransientTexture implements AutoCloseable, dev.chunkover.shandy.runtime.TextureResourceAccess {
    private final GpuTexture texture;
    private final GpuTextureView view;
    private boolean closed;

    private MinecraftTransientTexture(GpuTexture texture, GpuTextureView view) {
        this.texture = texture;
        this.view = view;
    }

    static MinecraftTransientTexture create(GpuDevice device, RenderResourceDescriptor descriptor) {
        Objects.requireNonNull(device, "device");
        Objects.requireNonNull(descriptor, "descriptor");
        if (!descriptor.dimensionsResolved()) {
            throw new IllegalArgumentException("Transient GPU resource dimensions must be resolved: " + descriptor.id());
        }
        if (descriptor.samples() != 1) {
            throw new UnsupportedOperationException("Multisampled graph resources are not supported yet: " + descriptor.id());
        }
        boolean storage = descriptor.usages().contains(RenderResourceDescriptor.Usage.STORAGE);
        boolean depthFormat = descriptor.format() == RenderResourceDescriptor.Format.DEPTH32F;
        if (storage && depthFormat) {
            throw new UnsupportedOperationException("Depth storage images are not supported: " + descriptor.id());
        }
        if (storage && NeoForgeVulkanDeviceAccess.activeDevice().isEmpty()) {
            throw new UnsupportedOperationException("Storage textures require the active Vulkan backend: " + descriptor.id());
        }
        if (depthFormat && descriptor.usages().contains(RenderResourceDescriptor.Usage.COLOR_ATTACHMENT)) {
            throw new IllegalArgumentException("Depth resources cannot declare COLOR_ATTACHMENT: " + descriptor.id());
        }
        if (!depthFormat && descriptor.usages().contains(RenderResourceDescriptor.Usage.DEPTH_ATTACHMENT)) {
            throw new IllegalArgumentException("Color resources cannot declare DEPTH_ATTACHMENT: " + descriptor.id());
        }
        if (depthFormat && !descriptor.usages().contains(RenderResourceDescriptor.Usage.DEPTH_ATTACHMENT)) {
            throw new IllegalArgumentException("DEPTH32F resources must declare DEPTH_ATTACHMENT: " + descriptor.id());
        }
        if (!depthFormat && !descriptor.usages().contains(RenderResourceDescriptor.Usage.COLOR_ATTACHMENT) && !storage) {
            throw new IllegalArgumentException("Color resources must declare COLOR_ATTACHMENT or STORAGE: " + descriptor.id());
        }

        GpuFormat format = switch (descriptor.format()) {
            case RGBA8 -> GpuFormat.RGBA8_UNORM;
            case RGBA16F -> GpuFormat.RGBA16_FLOAT;
            case DEPTH32F -> GpuFormat.D32_FLOAT;
        };
        int usage = 0;
        if (descriptor.usages().contains(RenderResourceDescriptor.Usage.SAMPLED)) {
            usage |= GpuTexture.USAGE_TEXTURE_BINDING;
        }
        if (descriptor.usages().contains(RenderResourceDescriptor.Usage.COLOR_ATTACHMENT)
                || descriptor.usages().contains(RenderResourceDescriptor.Usage.DEPTH_ATTACHMENT)) {
            usage |= GpuTexture.USAGE_RENDER_ATTACHMENT;
        }
        if (storage) {
            usage |= VulkanStorageTextureUsage.MARKER;
        }

        GpuTexture texture = device.createTexture(
                "Shandy Graph " + descriptor.id(),
                usage,
                format,
                descriptor.width(),
                descriptor.height(),
                1,
                1
        );
        try {
            return new MinecraftTransientTexture(texture, device.createTextureView(texture));
        } catch (RuntimeException | Error failure) {
            try {
                texture.close();
            } catch (RuntimeException | Error cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    GpuTexture texture() {
        ensureOpen();
        return texture;
    }

    @Override
    public GpuTextureView view() {
        ensureOpen();
        return view;
    }

    @Override
    public int width() {
        ensureOpen();
        return view.getWidth(0);
    }

    @Override
    public int height() {
        ensureOpen();
        return view.getHeight(0);
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("Transient graph texture is closed");
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        try {
            view.close();
        } finally {
            texture.close();
        }
    }
}
