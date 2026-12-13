package dev.chunkover.shandy.runtime;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FullscreenTargetSnapshotTest {
    @Test
    void storesBorrowedSceneAndOutputViews() {
        Object scene = new Object();
        Object output = new Object();

        FullscreenTargetSnapshot<Object> snapshot =
                new FullscreenTargetSnapshot<>(7, 2560, 1440, scene, output);

        assertEquals(7, snapshot.frameIndex());
        assertEquals(2560, snapshot.width());
        assertEquals(1440, snapshot.height());
        assertSame(scene, snapshot.sceneColorView());
        assertSame(output, snapshot.outputColorView());
    }

    @Test
    void acceptsFirstFrameAndMinimumDimensions() {
        FullscreenTargetSnapshot<Object> snapshot =
                new FullscreenTargetSnapshot<>(0, 1, 1, new Object(), new Object());

        assertEquals(0, snapshot.frameIndex());
        assertEquals(1, snapshot.width());
        assertEquals(1, snapshot.height());
    }

    @Test
    void rejectsInvalidFrameMetadata() {
        Object scene = new Object();
        Object output = new Object();

        assertThrows(IllegalArgumentException.class,
                () -> new FullscreenTargetSnapshot<>(-1, 1, 1, scene, output));
        assertThrows(IllegalArgumentException.class,
                () -> new FullscreenTargetSnapshot<>(0, 0, 1, scene, output));
        assertThrows(IllegalArgumentException.class,
                () -> new FullscreenTargetSnapshot<>(0, 1, 0, scene, output));
    }

    @Test
    void rejectsNullAndAliasedViews() {
        Object scene = new Object();
        Object output = new Object();

        assertThrows(NullPointerException.class,
                () -> new FullscreenTargetSnapshot<>(0, 1, 1, null, output));
        assertThrows(NullPointerException.class,
                () -> new FullscreenTargetSnapshot<>(0, 1, 1, scene, null));
        assertThrows(IllegalArgumentException.class,
                () -> new FullscreenTargetSnapshot<>(0, 1, 1, scene, scene));
    }
}
