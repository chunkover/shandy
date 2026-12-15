package dev.chunkover.shandy.neoforge;

import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.chunkover.shandy.api.EffectParameterBlock;
import dev.chunkover.shandy.api.FullscreenEffectPlan;
import dev.chunkover.shandy.api.PostProcessing;
import dev.chunkover.shandy.api.RenderPassProfile;
import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.runtime.FullscreenEffectController;
import dev.chunkover.shandy.runtime.FullscreenTargetSnapshot;
import dev.chunkover.shandy.runtime.PipelineCache;

import java.util.Optional;
import java.util.function.Consumer;

/**
 * Public NeoForge entry point for installing a resolved fullscreen effect plan.
 * Must be called on the Minecraft render thread after Shandy initialization.
 */
public final class NeoForgeFullscreenEffects {
    private static final Backend BACKEND = new Backend();

    private NeoForgeFullscreenEffects() {
    }

    /** Registers this loader adapter as the common Shandy post-processing backend. */
    public static void installAsDefaultBackend() {
        PostProcessing.installBackend(NeoForgeFullscreenEffects::install);
    }

    public static FullscreenEffectController<FullscreenTargetSnapshot<GpuTextureView>,
            CompiledRenderPipeline, GpuSampler> install(FullscreenEffectPlan plan) {
        return FullscreenEffectController.install(BACKEND, plan);
    }

    private static final class Backend implements FullscreenEffectController.Backend<
            FullscreenTargetSnapshot<GpuTextureView>, CompiledRenderPipeline, GpuSampler> {
        @Override
        public AutoCloseable acquireProgram(
                ShaderResourceId id, RenderPassProfile profile, boolean parameterized) {
            return NeoForgeShaderRuntimeService.acquireProgram(id, profile, parameterized);
        }

        @Override
        public void registerProgram(ShaderResourceId id, RenderPassProfile profile, boolean parameterized) {
            NeoForgeShaderRuntimeService.registerProgram(id, profile, parameterized);
        }

        @Override
        public Optional<? extends FullscreenEffectController.Lease<CompiledRenderPipeline>>
        tryAcquirePipeline(ShaderResourceId id) {
            return NeoForgeShaderRuntimeService.tryAcquirePipeline(id).map(Lease::new);
        }

        @Override
        public GpuSampler createSampler() {
            return NeoForgeRenderTargetEvents.createFullscreenSampler();
        }

        @Override
        public void renderEffect(FullscreenTargetSnapshot<GpuTextureView> snapshot,
                                 FullscreenEffectController.Lease<CompiledRenderPipeline> lease,
                                 GpuSampler sampler, EffectParameterBlock parameters) {
            NeoForgeRenderTargetEvents.renderFullscreenEffect(snapshot, unwrap(lease), sampler, parameters);
        }

        @Override
        public void composite(FullscreenTargetSnapshot<GpuTextureView> snapshot,
                              FullscreenEffectController.Lease<CompiledRenderPipeline> lease,
                              GpuSampler sampler) {
            NeoForgeRenderTargetEvents.compositeFullscreenEffect(snapshot, unwrap(lease), sampler);
        }

        @Override
        public AutoCloseable registerFrameListener(
                Consumer<FullscreenTargetSnapshot<GpuTextureView>> listener) {
            NeoForgeRenderTargetEvents.registerFullscreenTargetListener(listener);
            return () -> NeoForgeRenderTargetEvents.unregisterFullscreenTargetListener(listener);
        }

        private static PipelineCache.Lease<CompiledRenderPipeline> unwrap(
                FullscreenEffectController.Lease<CompiledRenderPipeline> lease) {
            if (!(lease instanceof Lease wrapped)) {
                throw new IllegalArgumentException("Lease was not created by the NeoForge fullscreen backend");
            }
            return wrapped.delegate;
        }
    }

    private static final class Lease
            implements FullscreenEffectController.Lease<CompiledRenderPipeline> {
        private final PipelineCache.Lease<CompiledRenderPipeline> delegate;

        private Lease(PipelineCache.Lease<CompiledRenderPipeline> delegate) {
            this.delegate = delegate;
        }

        @Override
        public CompiledRenderPipeline value() {
            return delegate.value();
        }

        @Override
        public void close() {
            delegate.close();
        }
    }
}
