package dev.chunkover.shandy.fabric;

import com.mojang.renderpearl.api.buffers.GpuBuffer;\nimport com.mojang.renderpearl.api.buffers.GpuBufferSlice;\nimport com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import dev.chunkover.shandy.api.BufferResourceDescriptor;

import java.util.Objects;\nimport java.nio.ByteBuffer;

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


    void write(GpuDevice device, long offset, ByteBuffer data) {
        Objects.requireNonNull(device, "device");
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

    static void copy(GpuDevice device, MinecraftGpuBuffer sourceOwner, long sourceOffset,
                     MinecraftGpuBuffer destinationOwner, long destinationOffset, long length) {
        Objects.requireNonNull(device, "device");
        GpuBuffer source = Objects.requireNonNull(sourceOwner, "sourceOwner").buffer();
        GpuBuffer destination = Objects.requireNonNull(destinationOwner, "destinationOwner").buffer();
        requireRange(sourceOffset, length, source.size());
        requireRange(destinationOffset, length, destination.size());
        if ((source.usage() & GpuBuffer.USAGE_COPY_SRC) == 0) {
            throw new UnsupportedOperationException("Source GPU buffer lacks copy-source usage");
        }
        if ((destination.usage() & GpuBuffer.USAGE_COPY_DST) == 0) {
            throw new UnsupportedOperationException("Destination GPU buffer lacks copy-destination usage");
        }
        if (length == 0) return;
        CommandEncoder encoder = device.createCommandEncoder();
        encoder.copyToBuffer(source.slice(sourceOffset, length),
                destination.slice(destinationOffset, length));
        encoder.submit();
    }

    private static void requireRange(long offset, long length, long capacity) {
        if (offset < 0 || length < 0 || offset > capacity || length > capacity - offset) {
            throw new IllegalArgumentException("Buffer range " + offset + "+" + length
                    + " exceeds capacity " + capacity);
        }
    }
\n    GpuBuffer buffer() {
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
