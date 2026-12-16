package dev.chunkover.shandy.runtime;

import java.nio.ByteBuffer;

/** Backend-neutral operations supported by an allocated GPU buffer. */
public interface BufferResourceAccess {
    long size();

    /** Uploads the remaining bytes of a buffer into this resource at the given byte offset. */
    void write(long offset, ByteBuffer data);

    /** Copies a bounded range from this resource into another GPU buffer. */
    void copyTo(long sourceOffset, BufferResourceAccess destination, long destinationOffset, long length);
}
