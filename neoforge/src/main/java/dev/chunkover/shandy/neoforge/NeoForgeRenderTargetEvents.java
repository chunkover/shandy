package dev.chunkover.shandy.neoforge;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.chunkover.shandy.Shandy;
import dev.chunkover.shandy.runtime.FullscreenTargetSnapshot;
import dev.chunkover.shandy.runtime.RenderTargetSnapshot;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.lifecycle.ClientStoppingEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * NeoForge adapter events for borrowing the main world color target and a
 * Shandy-owned fullscreen output target.
 *
 * <p>Listeners run synchronously from {@link RenderLevelStageEvent.AfterLevel},
 * after level rendering has completed. Both supplied views are borrowed and
 * valid only until the listener returns. Do not retain or close them, and do
 * not enqueue work that accesses them later.</p>
 */
public final class NeoForgeRenderTargetEvents {
    private static final CopyOnWriteArrayList<Consumer<RenderTargetSnapshot<GpuTextureView>>> MAIN_COLOR_LISTENERS =
            new CopyOnWriteArrayList<>();
    private static final CopyOnWriteArrayList<Consumer<FullscreenTargetSnapshot<GpuTextureView>>> FULLSCREEN_LISTENERS =
            new CopyOnWriteArrayList<>();
    private static final AtomicLong FRAME_INDEX = new AtomicLong();
    private static NeoForgeGpuBackend backend;
    private static MinecraftFullscreenTarget fullscreenTarget;

    private NeoForgeRenderTargetEvents() {
    }

    /**
     * Registers a synchronous listener for Minecraft's main world color target.
     * The supplied view is borrowed and callback-scoped.
     */
    public static void registerMainColorTargetListener(
            Consumer<RenderTargetSnapshot<GpuTextureView>> listener
    ) {
        MAIN_COLOR_LISTENERS.add(Objects.requireNonNull(listener, "listener"));
    }

    /** Removes a previously registered main-color listener. */
    public static void unregisterMainColorTargetListener(
            Consumer<RenderTargetSnapshot<GpuTextureView>> listener
    ) {
        MAIN_COLOR_LISTENERS.remove(Objects.requireNonNull(listener, "listener"));
    }

    /**
     * Registers a synchronous listener with a borrowed Minecraft scene input
     * and a distinct Shandy-owned RGBA8 output attachment. The output target
     * is retained and automatically resized by the adapter.
     */
    public static void registerFullscreenTargetListener(
            Consumer<FullscreenTargetSnapshot<GpuTextureView>> listener
    ) {
        FULLSCREEN_LISTENERS.add(Objects.requireNonNull(listener, "listener"));
    }

    /** Removes a previously registered fullscreen-target listener. */
    public static void unregisterFullscreenTargetListener(
            Consumer<FullscreenTargetSnapshot<GpuTextureView>> listener
    ) {
        FULLSCREEN_LISTENERS.remove(Objects.requireNonNull(listener, "listener"));
    }

    static void install() {
        NeoForge.EVENT_BUS.addListener(NeoForgeRenderTargetEvents::onAfterLevel);
        NeoForge.EVENT_BUS.addListener(NeoForgeRenderTargetEvents::onClientStopping);
    }

    private static void onClientStopping(ClientStoppingEvent event) {
        shutdownClientResources();
    }

    private static void onAfterLevel(RenderLevelStageEvent.AfterLevel event) {
        if (MAIN_COLOR_LISTENERS.isEmpty() && FULLSCREEN_LISTENERS.isEmpty()) {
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
        if (!isSampleableSceneColor(target, colorView)) {
            return;
        }

        int width = colorView.getWidth(0);
        int height = colorView.getHeight(0);
        long frameIndex = FRAME_INDEX.getAndIncrement();

        if (backend == null) {
            backend = new NeoForgeGpuBackend();
        }
        backend.runProbeOnce();

        if (!MAIN_COLOR_LISTENERS.isEmpty()) {
            RenderTargetSnapshot<GpuTextureView> snapshot = new RenderTargetSnapshot<>(
                    frameIndex, width, height, colorView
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

        if (FULLSCREEN_LISTENERS.isEmpty()) {
            return;
        }

        try {
            if (fullscreenTarget == null) {
                fullscreenTarget = new MinecraftFullscreenTarget(RenderSystem.getDevice(), width, height);
            } else {
                fullscreenTarget.resize(RenderSystem.getDevice(), width, height);
            }

            FullscreenTargetSnapshot<GpuTextureView> snapshot = new FullscreenTargetSnapshot<>(
                    frameIndex, width, height, colorView, fullscreenTarget.view()
            );
            for (Consumer<FullscreenTargetSnapshot<GpuTextureView>> listener : FULLSCREEN_LISTENERS) {
                try {
                    listener.accept(snapshot);
                } catch (RuntimeException failure) {
                    Shandy.LOGGER.log(
                            System.Logger.Level.ERROR,
                            "NeoForge fullscreen target listener failed",
                            failure
                    );
                }
            }
        } catch (RuntimeException failure) {
            Shandy.LOGGER.log(
                    System.Logger.Level.ERROR,
                    "Unable to prepare NeoForge fullscreen target",
                    failure
            );
        }
    }

    /**
     * Verifies the public RenderPearl texture metadata before exposing the
     * Minecraft-owned scene view to shader consumers. A view alone does not
     * imply texture-binding usage.
     */
    private static boolean isSampleableSceneColor(RenderTarget target, GpuTextureView view) {
        if (view == null || view.isClosed()) {
            return false;
        }
        GpuTexture texture = view.texture();
        if (texture == null || texture.isClosed()) {
            return false;
        }
        int requiredUsage = GpuTexture.USAGE_TEXTURE_BINDING;
        if ((texture.usage() & requiredUsage) != requiredUsage) {
            Shandy.LOGGER.log(
                    System.Logger.Level.WARNING,
                    "Skipping scene color callback: Minecraft main color texture is not sampleable"
            );
            return false;
        }
        int width = view.getWidth(0);
        int height = view.getHeight(0);
        if (width <= 0 || height <= 0 || width != target.width || height != target.height) {
            Shandy.LOGGER.log(
                    System.Logger.Level.WARNING,
                    "Skipping scene color callback: texture view dimensions do not match the active render target"
            );
            return false;
        }
        return true;
    }

    private static void shutdownClientResources() {
        runShutdownStep("NeoForgeShaderRuntimeService shutdown", NeoForgeShaderRuntimeService::shutdownIfInstalled);
        runShutdownStep("fullscreen target shutdown", NeoForgeRenderTargetEvents::closeFullscreenTarget);
        if (backend != null && backend.state() != dev.chunkover.shandy.runtime.BackendState.UNINITIALIZED) {
            runShutdownStep("GPU backend shutdown", backend::close);
        }
        backend = null;
    }

    private static void runShutdownStep(String operation, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException | Error failure) {
            Shandy.LOGGER.log(
                    System.Logger.Level.ERROR,
                    "Failed during " + operation,
                    failure
            );
        }
    }

    private static void closeFullscreenTarget() {
        if (fullscreenTarget == null) {
            return;
        }
        try {
            fullscreenTarget.close();
        } finally {
            fullscreenTarget = null;
        }
    }
}
