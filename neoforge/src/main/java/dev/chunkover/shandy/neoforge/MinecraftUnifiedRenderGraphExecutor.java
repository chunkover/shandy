package dev.chunkover.shandy.neoforge;

import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import dev.chunkover.shandy.runtime.UnifiedRenderGraphExecutor;
import dev.chunkover.shandy.runtime.UnifiedRenderGraphRuntime;

import java.util.Objects;

/**
 * Native adapter that records a mixed texture/buffer graph into one
 * RenderPearl command encoder and submits it once.
 */
final class MinecraftUnifiedRenderGraphExecutor {
    private MinecraftUnifiedRenderGraphExecutor() {}

    static UnifiedRenderGraphExecutor.ExecutionResult execute(
            GpuDevice device,
            UnifiedRenderGraphRuntime.AllocatedGraph graph,
            UnifiedRenderGraphExecutor.TextureResolver textureResolver,
            UnifiedRenderGraphExecutor.BufferResolver bufferResolver,
            PassRecorder recorder) {
        Objects.requireNonNull(device, "device");
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(textureResolver, "textureResolver");
        Objects.requireNonNull(bufferResolver, "bufferResolver");
        Objects.requireNonNull(recorder, "recorder");

        try (MinecraftFullscreenPass.Batch batch = MinecraftFullscreenPass.beginBatch()) {
            try (UnifiedRenderGraphExecutor.ExecutionScope scope = graph.executeScoped(
                    textureResolver, bufferResolver,
                    context -> {
                        if (!graph.bufferBarrierPlan().beforePass(context.pass().id()).isEmpty()) {
                            var vulkanEncoder = NeoForgeVulkanDeviceAccess.activeSharedGraphicsComputeEncoder()
                                    .orElseThrow(() -> new UnsupportedOperationException(
                                            "Graph buffer barriers require Vulkan with a shared graphics/compute queue family"));
                            NeoForgeVulkanBufferBarriers.recordBeforePass(vulkanEncoder, context, graph.bufferBarrierPlan());
                        }
                        if (!graph.textureBarrierPlan().beforePass(context.pass().id()).isEmpty()) {
                            var vulkanEncoder = NeoForgeVulkanDeviceAccess.activeGraphicsEncoder()
                                    .orElseThrow(() -> new UnsupportedOperationException(
                                            "Graph texture barriers require the active Vulkan graphics encoder"));
                            NeoForgeVulkanTextureBarriers.recordBeforePass(vulkanEncoder, context, graph.textureBarrierPlan());
                        }
                        if (context.pass().texturePass().isEmpty()
                                && context.pass().bufferPass().isPresent()
                                && context.pass().bufferPass().get().kind()
                                        == dev.chunkover.shandy.api.VersionedBufferGraph.PassKind.TRANSFER
                                && context.pass().bufferPass().get().inputs().size() == 1
                                && context.pass().bufferPass().get().outputs().size() == 1) {
                            var vulkanDevice = NeoForgeVulkanDeviceAccess.activeDevice();
                            if (vulkanDevice.isPresent()) {
                                var vulkanEncoder = NeoForgeVulkanDeviceAccess.activeGraphicsEncoder().orElseThrow();
                                NeoForgeVulkanBufferBarriers.recordTransfer(vulkanEncoder, context);
                            } else {
                                UnifiedRenderGraphExecutor.recordBufferTransfer(context);
                            }
                        } else {
                            recorder.record(device, batch.commandEncoder(device), context);
                        }
                    })) {
                UnifiedRenderGraphExecutor.ExecutionResult result = scope.result();
                if (result.executedPasses() > 0) {
                    if (NeoForgeVulkanDeviceAccess.activeDevice().isPresent()) {
                        var vulkanEncoder = NeoForgeVulkanDeviceAccess.activeGraphicsEncoder().orElseThrow(
                                () -> new IllegalStateException("Active Vulkan device has no graphics encoder"));
                        if (vulkanEncoder != batch.commandEncoder(device)) {
                            throw new IllegalStateException("Graph batch and active Vulkan encoder do not match");
                        }
                        Runnable releaseLeases = scope.detachLeaseRelease();
                        com.mojang.renderpearl.backend.vulkan.Destroyable retirement =
                                new com.mojang.renderpearl.backend.vulkan.Destroyable() {
                                    @Override public void destroy() { releaseLeases.run(); }
                                };
                        boolean queued = false;
                        try {
                            vulkanEncoder.queueForDestroy(retirement);
                            queued = true;
                            batch.submit();
                        } catch (RuntimeException | Error failure) {
                            if (queued) {
                                try { retirement.destroy(); }
                                catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
                            } else {
                                try { releaseLeases.run(); }
                                catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
                            }
                            throw failure;
                        }
                    } else {
                        batch.submit();
                    }
                }
                return result;
            }
        }
    }

    @FunctionalInterface
    interface PassRecorder {
        void record(GpuDevice device, CommandEncoder encoder,
                    UnifiedRenderGraphExecutor.PassContext context);
    }
}
