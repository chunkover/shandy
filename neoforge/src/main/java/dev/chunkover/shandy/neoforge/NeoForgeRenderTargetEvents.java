package dev.chunkover.shandy.neoforge;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.chunkover.shandy.Shandy;
import dev.chunkover.shandy.api.EffectParameterBlock;
import dev.chunkover.shandy.runtime.FullscreenTargetSnapshot;
import dev.chunkover.shandy.runtime.FullscreenChainTargetSnapshot;
import dev.chunkover.shandy.api.FullscreenEffectChainPlan;
import dev.chunkover.shandy.runtime.PipelineCache;
import dev.chunkover.shandy.runtime.RenderTargetSnapshot;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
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
    private static final CopyOnWriteArrayList<Consumer<FullscreenChainTargetSnapshot<GpuTextureView>>> CHAIN_LISTENERS =
            new CopyOnWriteArrayList<>();
    private static final AtomicLong FRAME_INDEX = new AtomicLong();
    private static final ThreadLocal<FullscreenTargetSnapshot<GpuTextureView>> ACTIVE_FULLSCREEN_SNAPSHOT =
            new ThreadLocal<>();
    private static final ThreadLocal<FullscreenChainTargetSnapshot<GpuTextureView>> ACTIVE_CHAIN_SNAPSHOT =
            new ThreadLocal<>();
    private static NeoForgeGpuBackend backend;
    private static MinecraftFullscreenTarget fullscreenTarget;
    private static MinecraftFullscreenTargetPair fullscreenTargetPair;
    private static boolean resourcesShutdown;
    private static boolean loggedFirstWorldRenderCallback;
    private static boolean loggedFirstEffectSubmission;
    private static boolean loggedFirstCompositeSubmission;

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
        if (!CHAIN_LISTENERS.isEmpty()) {
            throw new IllegalStateException("Single-effect and effect-chain listeners cannot be active together");
        }
        FULLSCREEN_LISTENERS.add(Objects.requireNonNull(listener, "listener"));
    }

    /** Removes a previously registered fullscreen-target listener. */
    public static void unregisterFullscreenTargetListener(
            Consumer<FullscreenTargetSnapshot<GpuTextureView>> listener
    ) {
        RenderSystem.assertOnRenderThread();
        FULLSCREEN_LISTENERS.remove(Objects.requireNonNull(listener, "listener"));
        if (FULLSCREEN_LISTENERS.isEmpty()) {
            closeFullscreenTarget();
        }
    }

    /** Registers a synchronous callback for an ordered ping-pong effect chain. */
    public static void registerFullscreenChainListener(
            Consumer<FullscreenChainTargetSnapshot<GpuTextureView>> listener
    ) {
        if (!FULLSCREEN_LISTENERS.isEmpty()) {
            throw new IllegalStateException("Single-effect and effect-chain listeners cannot be active together");
        }
        if (!CHAIN_LISTENERS.isEmpty()) {
            throw new IllegalStateException("Only one fullscreen effect-chain session may be active at a time");
        }
        CHAIN_LISTENERS.add(Objects.requireNonNull(listener, "listener"));
    }

    /** Removes a previously registered effect-chain callback. */
    public static void unregisterFullscreenChainListener(
            Consumer<FullscreenChainTargetSnapshot<GpuTextureView>> listener
    ) {
        RenderSystem.assertOnRenderThread();
        CHAIN_LISTENERS.remove(Objects.requireNonNull(listener, "listener"));
        if (CHAIN_LISTENERS.isEmpty()) {
            closeFullscreenTargetPair();
        }
    }

    /**
     * Creates a linear clamp-to-edge sampler for fullscreen effects.
     * The caller owns the sampler and must close it on the render thread.
     */
    public static GpuSampler createFullscreenSampler() {
        RenderSystem.assertOnRenderThread();
        return MinecraftFullscreenPass.createSampler(RenderSystem.getDevice());
    }

    /**
     * Executes the compiled fullscreen pipeline into the current callback's
     * Shandy-owned output. The snapshot must be the exact object supplied to
     * the active listener; execution and submission complete before return.
     *
     * <p>Register the program with {@code RenderPassProfile.FULLSCREEN_COLOR}.
     * The pipeline lease remains caller-owned and may be closed after this
     * method returns.</p>
     */
    public static void renderFullscreenEffect(
            FullscreenTargetSnapshot<GpuTextureView> snapshot,
            PipelineCache.Lease<CompiledRenderPipeline> pipeline,
            GpuSampler sampler,
            EffectParameterBlock parameters
    ) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(pipeline, "pipeline");
        Objects.requireNonNull(sampler, "sampler");
        if (ACTIVE_FULLSCREEN_SNAPSHOT.get() != snapshot) {
            throw new IllegalStateException(
                    "Fullscreen target snapshots are valid only inside their listener callback"
            );
        }
        GpuTextureView input = snapshot.sceneColorView();
        GpuTextureView output = snapshot.outputColorView();
        if (input.isClosed() || output.isClosed()) {
            throw new IllegalStateException("Fullscreen target view is closed");
        }
        GpuTexture inputTexture = input.texture();
        GpuTexture outputTexture = output.texture();
        if (inputTexture == null || outputTexture == null
                || inputTexture.isClosed() || outputTexture.isClosed()) {
            throw new IllegalStateException("Fullscreen source or output texture is closed");
        }
        if (inputTexture == outputTexture) {
            throw new IllegalArgumentException("Fullscreen input and output must use distinct textures");
        }
        if ((inputTexture.usage() & GpuTexture.USAGE_TEXTURE_BINDING) == 0) {
            throw new IllegalStateException("Scene color texture does not support texture sampling");
        }
        if ((outputTexture.usage() & GpuTexture.USAGE_RENDER_ATTACHMENT) == 0) {
            throw new IllegalStateException("Fullscreen output texture is not a render attachment");
        }
        if (outputTexture.getFormat() != GpuFormat.RGBA8_UNORM
                || output.getWidth(0) != snapshot.width()
                || output.getHeight(0) != snapshot.height()
                || input.getWidth(0) != snapshot.width()
                || input.getHeight(0) != snapshot.height()) {
            throw new IllegalStateException("Fullscreen input/output dimensions do not match the frame snapshot");
        }
        MinecraftFullscreenPass.execute(
                RenderSystem.getDevice(),
                pipeline.value(),
                input,
                output,
                sampler,
                snapshot.width(),
                snapshot.height(),
                parameters
        );
        if (!loggedFirstEffectSubmission) {
            loggedFirstEffectSubmission = true;
            Shandy.LOGGER.log(System.Logger.Level.INFO, "SHANDY_SMOKE: fullscreen-effect-submitted");
        }
    }

    /**
     * Composites the Shandy-owned fullscreen result back into Minecraft's main
     * color target. The pipeline must be compiled with
     * {@code RenderPassProfile.COLOR_ONLY} and sample {@code InSampler}.
     *
     * <p>This overwrites the main color attachment with the supplied result.
     * Call it after {@link #renderFullscreenEffect} in the same active callback.
     * The callback snapshot, pipeline lease, and sampler remain caller-owned;
     * submission completes before this method returns.</p>
     */
    public static void compositeFullscreenEffect(
            FullscreenTargetSnapshot<GpuTextureView> snapshot,
            PipelineCache.Lease<CompiledRenderPipeline> pipeline,
            GpuSampler sampler
    ) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(pipeline, "pipeline");
        Objects.requireNonNull(sampler, "sampler");
        if (ACTIVE_FULLSCREEN_SNAPSHOT.get() != snapshot) {
            throw new IllegalStateException(
                    "Fullscreen target snapshots are valid only inside their listener callback"
            );
        }

        GpuTextureView input = snapshot.outputColorView();
        GpuTextureView output = snapshot.sceneColorView();
        if (input.isClosed() || output.isClosed()) {
            throw new IllegalStateException("Fullscreen composite view is closed");
        }
        GpuTexture inputTexture = input.texture();
        GpuTexture outputTexture = output.texture();
        if (inputTexture == null || outputTexture == null
                || inputTexture.isClosed() || outputTexture.isClosed()) {
            throw new IllegalStateException("Fullscreen composite source or main target is closed");
        }
        if (inputTexture == outputTexture) {
            throw new IllegalArgumentException("Fullscreen composite input and output must use distinct textures");
        }
        if ((inputTexture.usage() & GpuTexture.USAGE_TEXTURE_BINDING) == 0) {
            throw new IllegalStateException("Fullscreen result texture does not support texture sampling");
        }
        if ((outputTexture.usage() & GpuTexture.USAGE_RENDER_ATTACHMENT) == 0) {
            throw new IllegalStateException("Minecraft main color texture is not a render attachment");
        }
        if (input.getWidth(0) != snapshot.width()
                || input.getHeight(0) != snapshot.height()
                || output.getWidth(0) != snapshot.width()
                || output.getHeight(0) != snapshot.height()) {
            throw new IllegalStateException("Fullscreen composite dimensions do not match the frame snapshot");
        }

        MinecraftFullscreenPass.executeComposite(
                RenderSystem.getDevice(),
                pipeline.value(),
                input,
                output,
                sampler,
                snapshot.width(),
                snapshot.height()
        );
        if (!loggedFirstCompositeSubmission) {
            loggedFirstCompositeSubmission = true;
            Shandy.LOGGER.log(System.Logger.Level.INFO, "SHANDY_SMOKE: fullscreen-composite-submitted");
        }
    }


    /** Executes one chain pass using the snapshot's declared ping-pong routing. */
    public static void renderFullscreenChainPass(
            FullscreenChainTargetSnapshot<GpuTextureView> snapshot,
            FullscreenEffectChainPlan.Pass pass,
            PipelineCache.Lease<CompiledRenderPipeline> pipeline,
            GpuSampler sampler,
            EffectParameterBlock parameters
    ) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(pass, "pass");
        Objects.requireNonNull(pipeline, "pipeline");
        Objects.requireNonNull(sampler, "sampler");
        if (ACTIVE_CHAIN_SNAPSHOT.get() != snapshot) {
            throw new IllegalStateException("Fullscreen chain snapshots are callback-scoped");
        }
        GpuTextureView input = snapshot.input(pass.input());
        GpuTextureView output = snapshot.output(pass.output());
        validateChainViews(snapshot, input, output);
        MinecraftFullscreenPass.execute(RenderSystem.getDevice(), pipeline.value(),
                input, output, sampler, snapshot.width(), snapshot.height(), parameters);
    }

    /** Composites the final ping-pong buffer into Minecraft's main color target. */
    public static void compositeFullscreenChain(
            FullscreenChainTargetSnapshot<GpuTextureView> snapshot,
            FullscreenEffectChainPlan.Buffer finalBuffer,
            PipelineCache.Lease<CompiledRenderPipeline> pipeline,
            GpuSampler sampler
    ) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(finalBuffer, "finalBuffer");
        Objects.requireNonNull(pipeline, "pipeline");
        Objects.requireNonNull(sampler, "sampler");
        if (ACTIVE_CHAIN_SNAPSHOT.get() != snapshot) {
            throw new IllegalStateException("Fullscreen chain snapshots are callback-scoped");
        }
        GpuTextureView input = snapshot.output(finalBuffer);
        GpuTextureView output = snapshot.sceneColorView();
        validateChainViews(snapshot, input, output);
        MinecraftFullscreenPass.executeComposite(RenderSystem.getDevice(), pipeline.value(),
                input, output, sampler, snapshot.width(), snapshot.height());
    }

    private static void validateChainViews(
            FullscreenChainTargetSnapshot<GpuTextureView> snapshot,
            GpuTextureView input,
            GpuTextureView output
    ) {
        if (input.isClosed() || output.isClosed()) {
            throw new IllegalStateException("Fullscreen chain view is closed");
        }
        GpuTexture inTexture = input.texture();
        GpuTexture outTexture = output.texture();
        if (inTexture == null || outTexture == null || inTexture.isClosed() || outTexture.isClosed()) {
            throw new IllegalStateException("Fullscreen chain texture is closed");
        }
        if (inTexture == outTexture) {
            throw new IllegalArgumentException("Fullscreen chain input and output must be distinct");
        }
        if ((inTexture.usage() & GpuTexture.USAGE_TEXTURE_BINDING) == 0
                || (outTexture.usage() & GpuTexture.USAGE_RENDER_ATTACHMENT) == 0) {
            throw new IllegalStateException("Fullscreen chain texture usage is incompatible");
        }
        if (input.getWidth(0) != snapshot.width() || input.getHeight(0) != snapshot.height()
                || output.getWidth(0) != snapshot.width() || output.getHeight(0) != snapshot.height()) {
            throw new IllegalStateException("Fullscreen chain dimensions do not match frame snapshot");
        }
    }

    private static void captureFullscreenChain(long frameIndex, int width, int height, GpuTextureView sceneView) {
        if (CHAIN_LISTENERS.isEmpty()) return;
        try {
            if (fullscreenTargetPair == null) {
                fullscreenTargetPair = new MinecraftFullscreenTargetPair(RenderSystem.getDevice(), width, height);
            } else {
                fullscreenTargetPair.resize(RenderSystem.getDevice(), width, height);
            }
            FullscreenChainTargetSnapshot<GpuTextureView> snapshot = new FullscreenChainTargetSnapshot<>(
                    frameIndex, width, height, sceneView,
                    fullscreenTargetPair.a().view(), fullscreenTargetPair.b().view()
            );
            for (Consumer<FullscreenChainTargetSnapshot<GpuTextureView>> listener : CHAIN_LISTENERS) {
                FullscreenChainTargetSnapshot<GpuTextureView> previous = ACTIVE_CHAIN_SNAPSHOT.get();
                ACTIVE_CHAIN_SNAPSHOT.set(snapshot);
                try {
                    listener.accept(snapshot);
                } catch (RuntimeException failure) {
                    Shandy.LOGGER.log(System.Logger.Level.ERROR, "NeoForge fullscreen chain listener failed", failure);
                } finally {
                    if (previous == null) ACTIVE_CHAIN_SNAPSHOT.remove();
                    else ACTIVE_CHAIN_SNAPSHOT.set(previous);
                }
            }
        } catch (RuntimeException failure) {
            Shandy.LOGGER.log(System.Logger.Level.ERROR,
                    "Unable to prepare NeoForge fullscreen chain targets", failure);
        }
    }

    static NeoForgeGpuBackend requireGpuBackend() {
        RenderSystem.assertOnRenderThread();
        if (backend == null) backend = new NeoForgeGpuBackend();
        backend.runProbeOnce();
        if (backend.state() != dev.chunkover.shandy.runtime.BackendState.READY) {
            throw new IllegalStateException("Shandy GPU backend is not ready");
        }
        return backend;
    }

    static void install() {
        NeoForge.EVENT_BUS.addListener(NeoForgeRenderTargetEvents::onAfterLevel);
    }

    private static void onAfterLevel(RenderLevelStageEvent.AfterLevel event) {
        if (MAIN_COLOR_LISTENERS.isEmpty() && FULLSCREEN_LISTENERS.isEmpty() && CHAIN_LISTENERS.isEmpty()) {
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
        if (!loggedFirstWorldRenderCallback) {
            loggedFirstWorldRenderCallback = true;
            Shandy.LOGGER.log(System.Logger.Level.INFO, "SHANDY_SMOKE: world-render-callback");
        }

        if (backend == null) {
            backend = new NeoForgeGpuBackend();
        }
        backend.runProbeOnce();

        if (!MAIN_COLOR_LISTENERS.isEmpty()) {
            GpuTextureView depthView = target.getDepthTextureView();
            RenderTargetSnapshot<GpuTextureView> snapshot = new RenderTargetSnapshot<>(
                    frameIndex, width, height, colorView,
                    isUsableDepthView(depthView, width, height)
                            ? java.util.Optional.of(depthView) : java.util.Optional.empty()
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
            captureFullscreenChain(frameIndex, width, height, colorView);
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
                FullscreenTargetSnapshot<GpuTextureView> previous = ACTIVE_FULLSCREEN_SNAPSHOT.get();
                ACTIVE_FULLSCREEN_SNAPSHOT.set(snapshot);
                try {
                    listener.accept(snapshot);
                } catch (RuntimeException failure) {
                    Shandy.LOGGER.log(
                            System.Logger.Level.ERROR,
                            "NeoForge fullscreen target listener failed",
                            failure
                    );
                } finally {
                    if (previous == null) {
                        ACTIVE_FULLSCREEN_SNAPSHOT.remove();
                    } else {
                        ACTIVE_FULLSCREEN_SNAPSHOT.set(previous);
                    }
                }
            }
        } catch (RuntimeException failure) {
            Shandy.LOGGER.log(
                    System.Logger.Level.ERROR,
                    "Unable to prepare NeoForge fullscreen target",
                    failure
            );
        }
        captureFullscreenChain(frameIndex, width, height, colorView);
    }

    /**
     * Validates the optional main-target depth view before exposing it to
     * frame-scoped graph consumers. Depth attachment use does not require
     * sampled-texture usage.
     */
    private static boolean isUsableDepthView(GpuTextureView view, int width, int height) {
        if (view == null || view.isClosed()) return false;
        GpuTexture texture = view.texture();
        return texture != null && !texture.isClosed()
                && texture.getFormat() == GpuFormat.D32_FLOAT
                && (texture.usage() & GpuTexture.USAGE_RENDER_ATTACHMENT) != 0
                && view.getWidth(0) == width && view.getHeight(0) == height;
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

    /** Invoked at the beginning of Minecraft.close, while GPU resources are still valid. */
    public static void onClientResourcesClosing() {
        RenderSystem.assertOnRenderThread();
        if (resourcesShutdown) return;

        // Keep failed owners reachable so a repeated close hook can retry them.
        // Every step is attempted even when an earlier step fails.
        boolean complete = true;
        complete &= runShutdownStep("NeoForgeShaderRuntimeService shutdown", NeoForgeShaderRuntimeService::shutdownIfInstalled);
        complete &= runShutdownStep("fullscreen target shutdown", NeoForgeRenderTargetEvents::closeFullscreenTarget);
        complete &= runShutdownStep("fullscreen target pair shutdown", NeoForgeRenderTargetEvents::closeFullscreenTargetPair);
        if (backend != null) {
            if (backend.state() == dev.chunkover.shandy.runtime.BackendState.UNINITIALIZED) {
                backend = null;
            } else if (runShutdownStep("GPU backend shutdown", backend::close)) {
                backend = null;
            } else {
                complete = false;
            }
        }
        resourcesShutdown = complete;
    }

    private static boolean runShutdownStep(String operation, Runnable action) {
        try {
            action.run();
            return true;
        } catch (RuntimeException | Error failure) {
            Shandy.LOGGER.log(
                    System.Logger.Level.ERROR,
                    "Failed during " + operation + "; retaining the owner for a possible retry",
                    failure
            );
            return false;
        }
    }

    private static void closeFullscreenTargetPair() {
        if (fullscreenTargetPair == null) return;
        fullscreenTargetPair.close();
        fullscreenTargetPair = null;
    }

    private static void closeFullscreenTarget() {
        if (fullscreenTarget == null) return;
        fullscreenTarget.close();
        fullscreenTarget = null;
    }
}
