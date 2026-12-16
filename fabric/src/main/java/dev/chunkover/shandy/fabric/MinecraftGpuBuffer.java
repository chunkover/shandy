package dev.chunkover.shandy.fabric;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.device.GpuDevice;
import dev.chunkover.shandy.api.BufferResourceDescriptor;

import java.util.Objects;

/** Owns a native RenderPearl buffer created from a common buffer descriptor. */
final class MinecraftGpuBuffer implements AutoCloseable {
    private final GpuBuffer buffer;
    private boolean closed;

    private MinecraftGpuBuffer(GpuBuffer buffer) {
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
                case STORAGE -> throw new UnsupportedOperationException(
                        "RenderPearl does not expose shader-storage buffer usage in this target: "
                                + descriptor.id());
            };
        }
        if (usage == 0) {
            throw new IllegalArgumentException("Buffer descriptor has no RenderPearl-compatible usage: "
                    + descriptor.id());
        }
        return new MinecraftGpuBuffer(device.createBuffer(
                () -> "Shandy Buffer " + descriptor.id(), usage, descriptor.byteSize()));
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
