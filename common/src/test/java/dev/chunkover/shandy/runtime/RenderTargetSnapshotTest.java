package dev.chunkover.shandy.runtime;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RenderTargetSnapshotTest {
    @Test
    void storesFrameScopedBorrowedTargetMetadata() {
        Object view = new Object();

        RenderTargetSnapshot<Object> snapshot = new RenderTargetSnapshot<>(12, 1920, 1080, view);

        assertEquals(12, snapshot.frameIndex());
        assertEquals(1920, snapshot.width());
        assertEquals(1080, snapshot.height());
        assertSame(view, snapshot.colorView());
    }

    @Test
    void exposesAnOptionalBorrowedDepthView() {
        Object color = new Object();
        Object depth = new Object();
        var snapshot = new RenderTargetSnapshot<>(7, 640, 360, color, java.util.Optional.of(depth));

        assertSame(color, snapshot.colorView());
        assertSame(depth, snapshot.depthView().orElseThrow());
        assertTrue(new RenderTargetSnapshot<>(8, 640, 360, color).depthView().isEmpty());
    }

    @Test
    void acceptsFirstFrameAndSmallestPositiveDimensions() {
        Object view = new Object();

        RenderTargetSnapshot<Object> snapshot = new RenderTargetSnapshot<>(0, 1, 1, view);

        assertEquals(0, snapshot.frameIndex());
        assertEquals(1, snapshot.width());
        assertEquals(1, snapshot.height());
        assertSame(view, snapshot.colorView());
    }

    @Test
    void rejectsInvalidFrameMetadata() {
        Object view = new Object();

        assertThrows(IllegalArgumentException.class,
                () -> new RenderTargetSnapshot<>(-1, 1920, 1080, view));
        assertThrows(IllegalArgumentException.class,
                () -> new RenderTargetSnapshot<>(0, 0, 1080, view));
        assertThrows(IllegalArgumentException.class,
                () -> new RenderTargetSnapshot<>(0, 1920, 0, view));
        assertThrows(IllegalArgumentException.class,
                () -> new RenderTargetSnapshot<>(0, 1920, -1, view));
        assertThrows(IllegalArgumentException.class,
                () -> new RenderTargetSnapshot<>(0, -1, 1080, view));
        assertThrows(NullPointerException.class,
                () -> new RenderTargetSnapshot<>(0, 1920, 1080, null));
    }
}
