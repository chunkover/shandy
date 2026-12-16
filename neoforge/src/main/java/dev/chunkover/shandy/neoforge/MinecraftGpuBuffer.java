package dev.chunkover.shandy.neoforge;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import dev.chunkover.shandy.api.BufferResourceDescriptor;
import dev.chunkover.shandy.runtime.BufferResourceAccess;

import java.nio.ByteBuffer;
import java.util.Objects;

/** Owns a native RenderPearl buffer created from a common buffer descriptor. */
final class MinecraftGpuBuffer implements AutoCloseable, BufferResourceAccess {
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
                case STORAGE -> throw new UnsupportedOperationException(
                        "RenderPearl does not expose shader-storage buffer usage in this target: "
                                + descriptor.id());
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
        if ((target.usage() & GpuBuffer.USAGE_COPY_DST) == 0) {
            throw new UnsupportedOperationException("GPU buffer was not allocated for copy destination usage");
        }
        if (length == 0) return;
        CommandEncoder encoder = device.createCommandEncoder();
        encoder.writeToBuffer(target.slice(offset, length), source);
        encoder.submit();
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
        CommandEncoder encoder = device.createCommandEncoder();
        encoder.copyToBuffer(sourceBuffer.slice(sourceOffset, length),
                destinationBuffer.slice(destinationOffset, length));
        encoder.submit();
    }

    private static void requireRange(long offset, long length, long capacity) {
        if (offset < 0 || length < 0 || offset > capacity || length > capacity - offset) {
            throw new IllegalArgumentException("Buffer range " + offset + "+" + length
                    + " exceeds capacity " + capacity);
        }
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
