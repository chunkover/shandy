package dev.chunkover.shandy.neoforge;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import dev.chunkover.shandy.api.BufferBarrierPlanner;
import dev.chunkover.shandy.neoforge.mixin.VulkanGpuBufferDirectAccessor;
import dev.chunkover.shandy.runtime.UnifiedRenderGraphExecutor;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VkBufferMemoryBarrier;
import org.lwjgl.vulkan.VkBufferCopy;

import java.util.List;
import java.util.Objects;

/** Records graph-derived buffer visibility barriers into RenderPearl's active Vulkan submission. */
final class NeoForgeVulkanBufferBarriers {
    private NeoForgeVulkanBufferBarriers() {}

    static void recordBeforePass(VulkanCommandEncoder encoder,
            UnifiedRenderGraphExecutor.PassContext context,
            BufferBarrierPlanner.Plan plan) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(encoder, "encoder");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(plan, "plan");
        List<BufferBarrierPlanner.Barrier> barriers = plan.beforePass(context.pass().id());
        if (barriers.isEmpty()) return;

        VulkanDevice device = NeoForgeVulkanDeviceAccess.activeDevice().orElseThrow(
                () -> new UnsupportedOperationException("Graph buffer barriers require the active Vulkan backend"));
        if (NeoForgeVulkanDeviceAccess.activeGraphicsEncoder().orElse(null) != encoder) {
            throw new UnsupportedOperationException("Graph buffer barriers require the active graphics encoder");
        }

        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkBufferMemoryBarrier.Buffer nativeBarriers = VkBufferMemoryBarrier.calloc(barriers.size(), stack);
            int sourceStages = 0;
            int destinationStages = 0;
            int index = 0;
            for (BufferBarrierPlanner.Barrier barrier : barriers) {
                if (barrier.sourceStage() == BufferBarrierPlanner.PipelineStage.COMPUTE_SHADER
                        || barrier.destinationStages().contains(BufferBarrierPlanner.PipelineStage.COMPUTE_SHADER)) {
                    if (NeoForgeVulkanDeviceAccess.activeSharedGraphicsComputeEncoder().orElse(null) != encoder) {
                        throw new UnsupportedOperationException(
                                "Compute-stage barriers require a shared graphics/compute queue family");
                    }
                }
                var bound = context.bufferInputs().values().stream()
                        .filter(input -> input.version().equals(barrier.resource()))
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException(
                                "Barrier resource is not an input of pass " + context.pass().id()
                                        + ": " + barrier.resource()));
                Object value = bound.nativeBuffer();
                if (!(value instanceof VulkanGpuBuffer.Direct nativeBuffer)) {
                    throw new UnsupportedOperationException(
                            "Graph barriers currently require RenderPearl Vulkan direct buffers");
                }
                if (nativeBuffer.isClosed()) throw new IllegalStateException("Cannot barrier a closed Vulkan buffer");
                if (((VulkanGpuBufferDirectAccessor) nativeBuffer).shandy$getDevice() != device) {
                    throw new IllegalArgumentException("Barrier buffer belongs to a different Vulkan device");
                }

                sourceStages |= stageMask(barrier.sourceStage());
                for (var stage : barrier.destinationStages()) destinationStages |= stageMask(stage);
                nativeBarriers.get(index++)
                        .sType$Default()
                        .srcAccessMask(accessMask(barrier.sourceAccess()))
                        .dstAccessMask(accessMask(barrier.destinationAccess()))
                        .srcQueueFamilyIndex(VK10.VK_QUEUE_FAMILY_IGNORED)
                        .dstQueueFamilyIndex(VK10.VK_QUEUE_FAMILY_IGNORED)
                        .buffer(nativeBuffer.vkBuffer())
                        .offset(0L)
                        .size(bound.descriptor().byteSize());
            }

            var commandBuffer = encoder.allocateAndBeginTransientCommandBuffer();
            VK10.vkCmdPipelineBarrier(commandBuffer, sourceStages, destinationStages, 0,
                    null, nativeBarriers, null);
            encoder.execute(commandBuffer);
        }
    }

    /** Records a standalone graph buffer copy directly into the ordered Vulkan submission. */
    static void recordTransfer(VulkanCommandEncoder encoder, UnifiedRenderGraphExecutor.PassContext context) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(encoder, "encoder");
        Objects.requireNonNull(context, "context");
        var pass = context.pass().bufferPass().orElseThrow(
                () -> new IllegalArgumentException("Expected a buffer transfer pass"));
        if (context.pass().texturePass().isPresent()
                || pass.kind() != dev.chunkover.shandy.api.VersionedBufferGraph.PassKind.TRANSFER
                || pass.inputs().size() != 1 || pass.outputs().size() != 1) {
            throw new IllegalArgumentException("Native Vulkan transfer requires one standalone source and destination");
        }
        var input = pass.inputs().getFirst();
        var output = pass.outputs().getFirst();
        var sourceBound = context.bufferInput(input.name());
        var destinationBound = context.bufferOutput(output.name());
        Object sourceValue = sourceBound.nativeBuffer();
        Object destinationValue = destinationBound.nativeBuffer();
        if (!(sourceValue instanceof VulkanGpuBuffer.Direct source)
                || !(destinationValue instanceof VulkanGpuBuffer.Direct destination)) {
            throw new UnsupportedOperationException("Native Vulkan transfer requires direct Vulkan buffers");
        }
        VulkanDevice device = NeoForgeVulkanDeviceAccess.activeDevice().orElseThrow(
                () -> new UnsupportedOperationException("Native Vulkan transfer requires the active Vulkan backend"));
        if (encoder != NeoForgeVulkanDeviceAccess.activeGraphicsEncoder().orElse(null)) {
            throw new IllegalStateException("Unexpected Vulkan encoder");
        }
        if (((dev.chunkover.shandy.neoforge.mixin.VulkanGpuBufferDirectAccessor) source).shandy$getDevice() != device
                || ((dev.chunkover.shandy.neoforge.mixin.VulkanGpuBufferDirectAccessor) destination).shandy$getDevice() != device) {
            throw new IllegalArgumentException("Transfer buffers belong to a different Vulkan device");
        }
        if (source.isClosed() || destination.isClosed()) {
            throw new IllegalStateException("Cannot transfer using a closed Vulkan buffer");
        }
        if (source.vkBuffer() == destination.vkBuffer()) {
            throw new IllegalArgumentException("A graph transfer cannot copy a buffer onto itself");
        }
        if ((source.usage() & GpuBuffer.USAGE_COPY_SRC) == 0
                || (destination.usage() & GpuBuffer.USAGE_COPY_DST) == 0) {
            throw new IllegalArgumentException("Native transfer buffers lack COPY_SOURCE/COPY_DESTINATION usage");
        }
        long sourceOffset = 0L;
        long destinationOffset = 0L;
        long length;
        if (pass.transferRegion().isPresent()) {
            var region = pass.transferRegion().get();
            sourceOffset = region.sourceOffset();
            destinationOffset = region.destinationOffset();
            length = region.length();
        } else {
            length = sourceBound.descriptor().byteSize();
            if (length != destinationBound.descriptor().byteSize()) {
                throw new IllegalArgumentException("Whole-buffer transfer requires equal buffer sizes");
            }
        }
        if (sourceOffset > sourceBound.descriptor().byteSize()
                || length > sourceBound.descriptor().byteSize() - sourceOffset
                || destinationOffset > destinationBound.descriptor().byteSize()
                || length > destinationBound.descriptor().byteSize() - destinationOffset) {
            throw new IllegalArgumentException("Native transfer range exceeds its declared buffer");
        }
        if (((sourceOffset | destinationOffset | length) & 3L) != 0L) {
            throw new IllegalArgumentException(
                    "Vulkan buffer copy offsets and length must be four-byte aligned");
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var copy = VkBufferCopy.calloc(1, stack)
                    .srcOffset(sourceOffset)
                    .dstOffset(destinationOffset)
                    .size(length);
            var commandBuffer = encoder.allocateAndBeginTransientCommandBuffer();
            VK10.vkCmdCopyBuffer(commandBuffer, source.vkBuffer(), destination.vkBuffer(), copy);
            encoder.execute(commandBuffer);
        }
    }

    private static int stageMask(BufferBarrierPlanner.PipelineStage stage) {
        return switch (stage) {
            case COMPUTE_SHADER -> VK10.VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT;
            case VERTEX_SHADER -> VK10.VK_PIPELINE_STAGE_VERTEX_SHADER_BIT;
            case FRAGMENT_SHADER -> VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT;
            case VERTEX_INPUT -> VK10.VK_PIPELINE_STAGE_VERTEX_INPUT_BIT;
            case DRAW_INDIRECT -> VK10.VK_PIPELINE_STAGE_DRAW_INDIRECT_BIT;
            case TRANSFER -> VK10.VK_PIPELINE_STAGE_TRANSFER_BIT;
        };
    }

    private static int accessMask(BufferBarrierPlanner.Access access) {
        return switch (access) {
            case SHADER_READ -> VK10.VK_ACCESS_SHADER_READ_BIT;
            case SHADER_WRITE -> VK10.VK_ACCESS_SHADER_WRITE_BIT;
            case UNIFORM_READ -> VK10.VK_ACCESS_UNIFORM_READ_BIT;
            case VERTEX_ATTRIBUTE_READ -> VK10.VK_ACCESS_VERTEX_ATTRIBUTE_READ_BIT;
            case INDEX_READ -> VK10.VK_ACCESS_INDEX_READ_BIT;
            case INDIRECT_COMMAND_READ -> VK10.VK_ACCESS_INDIRECT_COMMAND_READ_BIT;
            case TRANSFER_READ -> VK10.VK_ACCESS_TRANSFER_READ_BIT;
            case TRANSFER_WRITE -> VK10.VK_ACCESS_TRANSFER_WRITE_BIT;
        };
    }
}
