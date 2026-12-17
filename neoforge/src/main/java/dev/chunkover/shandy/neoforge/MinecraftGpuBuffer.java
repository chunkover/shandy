package dev.chunkover.shandy.neoforge;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.chunkover.shandy.api.BufferResourceDescriptor;
import dev.chunkover.shandy.runtime.BufferResourceAccess;
import dev.chunkover.shandy.runtime.NativeBufferResourceAccess;
import dev.chunkover.shandy.runtime.VulkanStorageBufferUsage;

import java.nio.ByteBuffer;
import java.util.Objects;

/** Owns a native RenderPearl buffer created from a common buffer descriptor. */
final class MinecraftGpuBuffer implements AutoCloseable, NativeBufferResourceAccess {
    private final GpuDevice device;
    private final GpuBuffer buffer;
    private boolean closed;

    private MinecraftGpuBuffer(GpuDevice device, GpuBuffer buffer) {
        this.device = device;
        this.buffer = buffer;
    }

    static MinecraftGpuBuffer create(GpuDevice device, BufferResourceDescriptor descriptor) {
        Objects.requireNonNull(device, "device");
        Objects.requireNonNull(descriptor, "descriptor");
        int usage = 0;
        for (BufferResourceDescriptor.Usage requested : descriptor.usages()) {
            usage |= switch (requested) {
                case UNIFORM -> GpuBuffer.USAGE_UNIFORM;
                case VERTEX -> GpuBuffer.USAGE_VERTEX;
                case INDEX -> GpuBuffer.USAGE_INDEX;
                case INDIRECT -> GpuBuffer.USAGE_INDIRECT_PARAMETERS;
                case COPY_SOURCE -> GpuBuffer.USAGE_COPY_SRC;
                case COPY_DESTINATION -> GpuBuffer.USAGE_COPY_DST;
                case MAP_WRITE -> GpuBuffer.USAGE_MAP_WRITE;
                case STORAGE -> {
                    if (device != RenderSystem.getDevice()
                            || NeoForgeVulkanDeviceAccess.activeDevice().isEmpty()) {
                        throw new UnsupportedOperationException(
                                "Shader-storage buffers require the active Vulkan backend: " + descriptor.id());
                    }
                    yield VulkanStorageBufferUsage.MARKER;
                }
            };
        }
        if (usage == 0) {
            throw new IllegalArgumentException("Buffer descriptor has no RenderPearl-compatible usage: "
                    + descriptor.id());
        }
        return new MinecraftGpuBuffer(device, device.createBuffer(
                () -> "Shandy Buffer " + descriptor.id(), usage, descriptor.byteSize()));
    }

    @Override
    public void write(long offset, ByteBuffer data) {
        Objects.requireNonNull(data, "data");
        GpuBuffer target = buffer();
        ByteBuffer source = data.slice();
        int length = source.remaining();
        requireRange(offset, length, target.size());
        if (length == 0) return;
        if ((target.usage() & GpuBuffer.USAGE_COPY_DST) != 0) {
            MinecraftFullscreenPass.recordBufferWrite(device, target, offset, source);
            return;
        }
        if ((target.usage() & GpuBuffer.USAGE_MAP_WRITE) != 0) {
            if (MinecraftFullscreenPass.hasActiveBatch()) {
                throw new IllegalStateException(
                        "Mapped buffer writes cannot be interleaved with an active GPU command batch");
            }
            try (var mapped = target.map(offset, length, false, true)) {
                mapped.data().put(source);
            }
            return;
        }
        throw new UnsupportedOperationException(
                "GPU buffer requires COPY_DESTINATION or MAP_WRITE usage for uploads");
    }

    @Override
    public long size() {
        return buffer().size();
    }

    @Override
    public void copyTo(long sourceOffset, BufferResourceAccess destination,
                       long destinationOffset, long length) {
        if (!(destination instanceof MinecraftGpuBuffer target)) {
            throw new IllegalArgumentException("GPU buffer copy requires a buffer from the same backend");
        }
        if (target.device != device) {
            throw new IllegalArgumentException("GPU buffer copy requires buffers from the same device");
        }
        GpuBuffer sourceBuffer = buffer();
        GpuBuffer destinationBuffer = target.buffer();
        requireRange(sourceOffset, length, sourceBuffer.size());
        requireRange(destinationOffset, length, destinationBuffer.size());
        if ((sourceBuffer.usage() & GpuBuffer.USAGE_COPY_SRC) == 0) {
            throw new UnsupportedOperationException("Source GPU buffer lacks copy-source usage");
        }
        if ((destinationBuffer.usage() & GpuBuffer.USAGE_COPY_DST) == 0) {
            throw new UnsupportedOperationException("Destination GPU buffer lacks copy-destination usage");
        }
        if (length == 0) return;
        MinecraftFullscreenPass.recordBufferCopy(device, sourceBuffer, sourceOffset,
                destinationBuffer, destinationOffset, length);
    }

    private static void requireRange(long offset, long length, long capacity) {
        if (offset < 0 || length < 0 || offset > capacity || length > capacity - offset) {
            throw new IllegalArgumentException("Buffer range " + offset + "+" + length
                    + " exceeds capacity " + capacity);
        }
    }

    @Override
    public GpuBuffer nativeBuffer() {
        return buffer();
    }

    GpuBuffer buffer() {
        if (closed || buffer.isClosed()) {
            throw new IllegalStateException("Shandy GPU buffer is closed");
        }
        return buffer;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        buffer.close();
    }
}
