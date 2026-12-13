package dev.chunkover.shandy.neoforge;

import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.chunkover.shandy.Shandy;
import dev.chunkover.shandy.runtime.RenderTargetSnapshot;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.lifecycle.ClientStoppingEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * NeoForge adapter events for borrowing the main world color target.
 *
 * <p>Listeners run synchronously from {@link RenderLevelStageEvent.AfterLevel},
 * after level rendering has completed. The supplied texture view is borrowed
 * and is valid only until the listener returns. Do not retain or close it, and
 * do not enqueue work that accesses it later.</p>
 */
public final class NeoForgeRenderTargetEvents {
    private static final CopyOnWriteArrayList<Consumer<RenderTargetSnapshot<GpuTextureView>>> MAIN_COLOR_LISTENERS =
            new CopyOnWriteArrayList<>();
    private static final AtomicLong FRAME_INDEX = new AtomicLong();
    private static NeoForgeGpuBackend backend;

    private NeoForgeRenderTargetEvents() {
    }

    /**
     * Registers a synchronous listener for the main world color target.
     * Registration is thread-safe; callbacks execute during the client render stage.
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
        NeoForge.EVENT_BUS.addListener(NeoForgeRenderTargetEvents::onAfterLevel);
        NeoForge.EVENT_BUS.addListener(NeoForgeRenderTargetEvents::onClientStopping);
    }

    private static void onClientStopping(ClientStoppingEvent event) {
        NeoForgeShaderRuntimeService.shutdownIfInstalled();
        if (backend != null && backend.state() != dev.chunkover.shandy.runtime.BackendState.UNINITIALIZED) {
            backend.close();
        }
        backend = null;
    }

    private static void onAfterLevel(RenderLevelStageEvent.AfterLevel event) {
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

        if (backend == null) {
            backend = new NeoForgeGpuBackend();
        }
        backend.runProbeOnce();

        if (MAIN_COLOR_LISTENERS.isEmpty()) {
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
                        "NeoForge main color target listener failed",
                        failure
                );
            }
        }
    }
}
