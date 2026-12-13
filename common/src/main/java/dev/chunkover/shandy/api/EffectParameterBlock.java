package dev.chunkover.shandy.api;

import java.nio.ByteBuffer;
import java.util.Objects;

/** Immutable ownership wrapper for a packed effect uniform block. */
public final class EffectParameterBlock {
    private final ByteBuffer bytes;
    private final int parameterCount;

    EffectParameterBlock(ByteBuffer source, int parameterCount) {
        Objects.requireNonNull(source, "source");
        if (parameterCount < 0) throw new IllegalArgumentException("parameterCount must not be negative");
        this.parameterCount = parameterCount;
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

    public boolean isEmpty() {
        return parameterCount == 0;
    }

    public int parameterCount() {
        return parameterCount;
    }

    public int byteSize() {
        return bytes.capacity();
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof EffectParameterBlock block)) return false;
        return parameterCount == block.parameterCount && data().equals(block.data());
    }

    @Override
    public int hashCode() {
        return 31 * Integer.hashCode(parameterCount) + data().hashCode();
    }
}
