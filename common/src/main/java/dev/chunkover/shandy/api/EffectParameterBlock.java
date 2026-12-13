package dev.chunkover.shandy.api;

import java.nio.ByteBuffer;
import java.util.Objects;

/** Immutable ownership wrapper for a packed effect uniform block. */
public final class EffectParameterBlock {
    private final ByteBuffer bytes;

    EffectParameterBlock(ByteBuffer source) {
        Objects.requireNonNull(source, "source");
        ByteBuffer copy = ByteBuffer.allocateDirect(source.capacity()).order(source.order());
        ByteBuffer view = source.asReadOnlyBuffer();
        view.clear();
        copy.put(view);
        copy.flip();
        this.bytes = copy.asReadOnlyBuffer().order(source.order());
    }

    /** Returns a fresh read-only view positioned at byte zero. */
    public ByteBuffer data() {
        ByteBuffer view = bytes.asReadOnlyBuffer().order(bytes.order());
        view.position(0);
        return view;
    }

    public int byteSize() {
        return bytes.capacity();
    }
}
