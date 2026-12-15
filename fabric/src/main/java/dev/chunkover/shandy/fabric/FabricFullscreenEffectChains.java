package dev.chunkover.shandy.fabric;

import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.chunkover.shandy.api.EffectParameterBlock;
import dev.chunkover.shandy.api.FullscreenEffectChainPlan;
import dev.chunkover.shandy.api.RenderPassProfile;
import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.runtime.FullscreenChainTargetSnapshot;
import dev.chunkover.shandy.runtime.FullscreenEffectChainController;
import dev.chunkover.shandy.runtime.PipelineCache;

import java.util.Optional;
import java.util.function.Consumer;

/** Public Fabric adapter for ordered fullscreen effect chains. */
public final class FabricFullscreenEffectChains {
    private static final Backend BACKEND = new Backend();

    private FabricFullscreenEffectChains() {}

    /** Installs a resolved chain on the Minecraft render thread. */
    public static FullscreenEffectChainController<FullscreenChainTargetSnapshot<GpuTextureView>,
            CompiledRenderPipeline, GpuSampler> install(FullscreenEffectChainPlan plan) {
        return FullscreenEffectChainController.install(BACKEND, plan);
    }

    private static final class Backend implements FullscreenEffectChainController.Backend<
            FullscreenChainTargetSnapshot<GpuTextureView>, CompiledRenderPipeline, GpuSampler> {
        @Override
        public AutoCloseable acquireProgram(
                ShaderResourceId id, RenderPassProfile profile, boolean parameterized) {
            return FabricShaderRuntimeService.acquireProgram(id, profile, parameterized);
        }

        @Override public void registerProgram(ShaderResourceId id, RenderPassProfile profile, boolean parameterized) {
            FabricShaderRuntimeService.registerProgram(id, profile, parameterized);
        }

        @Override public Optional<? extends FullscreenEffectChainController.Lease<CompiledRenderPipeline>>
        tryAcquirePipeline(ShaderResourceId id) {
            return FabricShaderRuntimeService.tryAcquirePipeline(id).map(Lease::new);
        }

        @Override public FullscreenEffectChainController.FrameSubmission beginFrame() {
            MinecraftFullscreenPass.Batch batch =
                    MinecraftFullscreenPass.beginBatch(net.minecraft.client.renderer.RenderSystem.getDevice());
            return new FullscreenEffectChainController.FrameSubmission() {
                @Override public void submit() { batch.submit(); }
                @Override public void close() { batch.close(); }
            };
        }

        @Override public GpuSampler createSampler() {
            return FabricRenderTargetEvents.createFullscreenSampler();
        }

        @Override public void renderPass(FullscreenChainTargetSnapshot<GpuTextureView> snapshot,
                FullscreenEffectChainPlan.Pass pass,
                FullscreenEffectChainController.Lease<CompiledRenderPipeline> lease, GpuSampler sampler, EffectParameterBlock parameters) {
            FabricRenderTargetEvents.renderFullscreenChainPass(snapshot, pass, unwrap(lease), sampler, parameters);
        }

        @Override public void composite(FullscreenChainTargetSnapshot<GpuTextureView> snapshot,
                FullscreenEffectChainPlan.Buffer finalBuffer,
                FullscreenEffectChainController.Lease<CompiledRenderPipeline> lease, GpuSampler sampler) {
            FabricRenderTargetEvents.compositeFullscreenChain(snapshot, finalBuffer, unwrap(lease), sampler);
        }

        @Override public AutoCloseable registerFrameListener(
                Consumer<FullscreenChainTargetSnapshot<GpuTextureView>> listener) {
            FabricRenderTargetEvents.registerFullscreenChainListener(listener);
            return () -> FabricRenderTargetEvents.unregisterFullscreenChainListener(listener);
        }

        private static PipelineCache.Lease<CompiledRenderPipeline> unwrap(
                FullscreenEffectChainController.Lease<CompiledRenderPipeline> lease) {
            if (!(lease instanceof Lease wrapped)) {
                throw new IllegalArgumentException("Lease was not created by the Fabric chain backend");
            }
            return wrapped.delegate;
        }
    }

    private static final class Lease implements FullscreenEffectChainController.Lease<CompiledRenderPipeline> {
        private final PipelineCache.Lease<CompiledRenderPipeline> delegate;
        private Lease(PipelineCache.Lease<CompiledRenderPipeline> delegate) { this.delegate = delegate; }
        @Override public CompiledRenderPipeline value() { return delegate.value(); }
        @Override public void close() { delegate.close(); }
    }
}
