package dev.chunkover.shandy.runtime;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.*;

class BufferResourceAccessTest {
    @Test
    void contractExposesSizeUploadAndCopyWithoutLoaderTypes() {
        BufferResourceAccess access = new BufferResourceAccess() {
            @Override public long size() { return 32; }
            @Override public void write(long offset, ByteBuffer data) {}
            @Override public void copyTo(long sourceOffset, BufferResourceAccess destination,
                                         long destinationOffset, long length) {}
        };
        assertEquals(32, access.size());
    }
}
