package dev.chunkover.shandy.neoforge;

import com.mojang.renderpearl.api.device.GpuDevice;
import java.util.Objects;

/**
 * Owns two distinct, equally-sized intermediate targets for fullscreen
 * ping-pong rendering. Replacement is transactional across both allocations.
 * All operations must run on Minecraft's render thread.
 */
final class MinecraftFullscreenTargetPair implements AutoCloseable {
    private MinecraftFullscreenTarget a;
    private MinecraftFullscreenTarget b;

    MinecraftFullscreenTargetPair(GpuDevice device, int width, int height) {
        resize(device, width, height);
    }

    void resize(GpuDevice device, int width, int height) {
        Objects.requireNonNull(device, "device");
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Target dimensions must be positive");
        if (a != null && a.width() == width && a.height() == height) return;

        MinecraftFullscreenTarget nextA = new MinecraftFullscreenTarget(device, width, height);
        MinecraftFullscreenTarget nextB;
        try {
            nextB = new MinecraftFullscreenTarget(device, width, height);
        } catch (RuntimeException | Error failure) {
            try { nextA.close(); } catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }

        MinecraftFullscreenTarget oldA = a;
        MinecraftFullscreenTarget oldB = b;
        a = nextA;
        b = nextB;
        Throwable failure = closeBoth(oldA, oldB);
        if (failure instanceof Error error) throw error;
        if (failure instanceof RuntimeException runtime) throw runtime;
    }

    MinecraftFullscreenTarget a() { ensureOpen(); return a; }
    MinecraftFullscreenTarget b() { ensureOpen(); return b; }

    @Override public void close() {
        MinecraftFullscreenTarget oldA = a, oldB = b;
        a = null; b = null;
        Throwable failure = closeBoth(oldA, oldB);
        if (failure instanceof Error error) throw error;
        if (failure instanceof RuntimeException runtime) throw runtime;
    }

    private void ensureOpen() {
        if (a == null || b == null) throw new IllegalStateException("Fullscreen target pair is closed");
    }

    private static Throwable closeBoth(MinecraftFullscreenTarget a, MinecraftFullscreenTarget b) {
        Throwable failure = null;
        if (a != null) try { a.close(); } catch (RuntimeException | Error e) { failure = e; }
        if (b != null) try { b.close(); } catch (RuntimeException | Error e) {
            if (failure == null) failure = e; else failure.addSuppressed(e);
        }
        return failure;
    }
}
