package dev.chunkover.shandy.neoforge;

import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.textures.GpuSampler;
import dev.chunkover.shandy.api.VersionedRenderGraph;
import dev.chunkover.shandy.api.VersionedRenderGraphCompiler;
import dev.chunkover.shandy.runtime.RenderGraphExecutor;
import dev.chunkover.shandy.runtime.RenderGraphRuntime;
import dev.chunkover.shandy.runtime.TransientResourceAllocator;
import java.util.Objects;
import java.util.function.Function;

/**
 * Native NeoForge executor for the first supported Render Graph pass shape:
 * one sampled color input and one color-attachment output per fullscreen pass.
 *
 * <p>All passes are recorded into one RenderPearl command encoder and submitted
 * once. Resource leases remain held through submission. Multiple color outputs, arbitrary binding layouts, and GPU-completion fences
 * are not implemented by this adapter yet.</p>
 */
final class MinecraftRenderGraphExecutor {
    private MinecraftRenderGraphExecutor() {}

    static RenderGraphExecutor.ExecutionResult execute(
            GpuDevice device,
            VersionedRenderGraphCompiler.CompiledGraph graph,
            TransientResourceAllocator.AllocationSet<Object> transientAllocations,
            RenderGraphExecutor.ResourceResolver<Object> externalResources,
            Function<VersionedRenderGraph.Pass, CompiledRenderPipeline> pipelines,
            GpuSampler sampler
    ) {
        Objects.requireNonNull(device, "device");
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(externalResources, "externalResources");
        Objects.requireNonNull(pipelines, "pipelines");
        Objects.requireNonNull(sampler, "sampler");

        try (MinecraftFullscreenPass.Batch batch = MinecraftFullscreenPass.beginBatch()) {
            try (RenderGraphExecutor.ExecutionScope<Object> scope =
                         RenderGraphExecutor.executeScoped(graph, transientAllocations, externalResources, context -> {
                             CompiledRenderPipeline pipeline = Objects.requireNonNull(
                                     pipelines.apply(context.pass()),
                                     "No compiled pipeline for graph pass " + context.pass().id());
                             MinecraftFullscreenPass.executeGraphColorPass(device, pipeline, context, sampler);
                         })) {
                batch.submit();
                return scope.result();
            }
        }
    }
    /**
     * Executes a graph prepared and allocated through the common
     * {@link RenderGraphRuntime} entry point.
     */
    static RenderGraphExecutor.ExecutionResult execute(
            GpuDevice device,
            RenderGraphRuntime.AllocatedGraph<Object> graph,
            RenderGraphExecutor.ResourceResolver<Object> externalResources,
            Function<VersionedRenderGraph.Pass, CompiledRenderPipeline> pipelines,
            GpuSampler sampler
    ) {
        Objects.requireNonNull(device, "device");
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(externalResources, "externalResources");
        Objects.requireNonNull(pipelines, "pipelines");
        Objects.requireNonNull(sampler, "sampler");

        try (MinecraftFullscreenPass.Batch batch = MinecraftFullscreenPass.beginBatch()) {
            try (RenderGraphRuntime.ExecutionScope<Object> scope =
                         graph.executeScoped(externalResources, context -> {
                             CompiledRenderPipeline pipeline = Objects.requireNonNull(
                                     pipelines.apply(context.pass()),
                                     "No compiled pipeline for graph pass " + context.pass().id());
                             MinecraftFullscreenPass.executeGraphColorPass(device, pipeline, context, sampler);
                         })) {
                batch.submit();
                return scope.result();
            }
        }
    }

}
