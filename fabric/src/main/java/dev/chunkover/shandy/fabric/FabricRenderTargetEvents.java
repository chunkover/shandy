package dev.chunkover.shandy.fabric;

import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.chunkover.shandy.Shandy;
import dev.chunkover.shandy.runtime.RenderTargetSnapshot;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderTarget;

import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Fabric adapter events for borrowing the main world color target.
 *
 * <p>Listeners run synchronously from {@code AFTER_RENDER_PASS}, after
 * Minecraft's main level render pass has closed. The supplied texture view is
 * borrowed and is valid only until the listener returns. Do not retain or close
 * it, and do not enqueue work that accesses it later.</p>
 */
public final class FabricRenderTargetEvents {
    private static final CopyOnWriteArrayList<Consumer<RenderTargetSnapshot<GpuTextureView>>> MAIN_COLOR_LISTENERS =
            new CopyOnWriteArrayList<>();
    private static final AtomicLong FRAME_INDEX = new AtomicLong();

    private FabricRenderTargetEvents() {
    }

    /**
     * Registers a synchronous listener for the main world color target.
     * Registration is thread-safe; callbacks execute on Minecraft's render thread.
     */
    public static void registerMainColorTargetListener(
            Consumer<RenderTargetSnapshot<GpuTextureView>> listener
    ) {
        MAIN_COLOR_LISTENERS.add(Objects.requireNonNull(listener, "listener"));
    }

    /** Removes a previously registered listener. */
    public static void unregisterMainColorTargetListener(
            Consumer<RenderTargetSnapshot<GpuTextureView>> listener
    ) {
        MAIN_COLOR_LISTENERS.remove(Objects.requireNonNull(listener, "listener"));
    }

    static void install() {
        LevelRenderEvents.AFTER_RENDER_PASS.register(context -> captureMainColorTarget());
    }

    private static void captureMainColorTarget() {
        if (MAIN_COLOR_LISTENERS.isEmpty()) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.gameRenderer == null) {
            return;
        }

        RenderTarget target = minecraft.gameRenderer.mainRenderTarget();
        if (target == null) {
            return;
        }

        GpuTextureView colorView = target.getColorTextureView();
        if (colorView == null || colorView.isClosed()) {
            return;
        }

        RenderTargetSnapshot<GpuTextureView> snapshot = new RenderTargetSnapshot<>(
                FRAME_INDEX.getAndIncrement(),
                colorView.getWidth(0),
                colorView.getHeight(0),
                colorView
        );

        for (Consumer<RenderTargetSnapshot<GpuTextureView>> listener : MAIN_COLOR_LISTENERS) {
            try {
                listener.accept(snapshot);
            } catch (RuntimeException failure) {
                Shandy.LOGGER.log(
                        System.Logger.Level.ERROR,
                        "Fabric main color target listener failed",
                        failure
                );
            }
        }
    }
}
