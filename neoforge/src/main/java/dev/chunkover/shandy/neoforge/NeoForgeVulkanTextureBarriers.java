package dev.chunkover.shandy.neoforge;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTexture;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTextureView;
import dev.chunkover.shandy.api.TextureBarrierPlanner;
import dev.chunkover.shandy.runtime.VulkanStorageTextureUsage;
import dev.chunkover.shandy.neoforge.mixin.VulkanGpuTextureViewAccessor;
import dev.chunkover.shandy.runtime.UnifiedRenderGraphExecutor;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VkImageMemoryBarrier;
import org.lwjgl.vulkan.VkImageSubresourceRange;

import java.util.List;
import java.util.Objects;

/** Records graph-derived Vulkan image memory barriers and layout transitions. */
final class NeoForgeVulkanTextureBarriers {
    private NeoForgeVulkanTextureBarriers() {}

    static void recordBeforePass(VulkanCommandEncoder encoder,
            UnifiedRenderGraphExecutor.PassContext context, TextureBarrierPlanner.Plan plan) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(encoder, "encoder");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(plan, "plan");
        List<TextureBarrierPlanner.Barrier> barriers = plan.beforePass(context.pass().id());
        if (barriers.isEmpty()) return;

        VulkanDevice device = NeoForgeVulkanDeviceAccess.activeDevice().orElseThrow(
                () -> new UnsupportedOperationException("Graph image barriers require the active Vulkan backend"));
        if (NeoForgeVulkanDeviceAccess.activeGraphicsEncoder().orElse(null) != encoder) {
            throw new UnsupportedOperationException("Graph image barriers require the active graphics encoder");
        }

        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkImageMemoryBarrier.Buffer nativeBarriers = VkImageMemoryBarrier.calloc(barriers.size(), stack);
            int sourceStages = 0;
            int destinationStages = 0;
            for (int index = 0; index < barriers.size(); index++) {
                TextureBarrierPlanner.Barrier barrier = barriers.get(index);
                if (barrier.sourceStages().contains(TextureBarrierPlanner.PipelineStage.COMPUTE_SHADER)
                        || barrier.destinationStages().contains(TextureBarrierPlanner.PipelineStage.COMPUTE_SHADER)) {
                    if (NeoForgeVulkanDeviceAccess.activeSharedGraphicsComputeEncoder().orElse(null) != encoder) {
                        throw new UnsupportedOperationException(
                                "Compute-stage image barriers require a shared graphics/compute queue family");
                    }
                }
                var bound = context.textureInputs().values().stream()
                        .filter(input -> input.version().equals(barrier.resource()))
                        .findFirst()
                        .orElseGet(() -> context.textureOutputs().values().stream()
                                .filter(output -> output.version().equals(barrier.resource()))
                                .findFirst()
                                .orElseThrow(() -> new IllegalStateException(
                                        "Barrier image is neither an input nor an output of pass "
                                                + context.pass().id() + ": " + barrier.resource())));
                Object value = bound.view();
                if (!(value instanceof VulkanGpuTextureView nativeView)
                        || !(nativeView.texture() instanceof VulkanGpuTexture texture)) {
                    throw new UnsupportedOperationException(
                            "Graph image barriers require RenderPearl Vulkan texture views");
                }
                if (nativeView.isClosed() || texture.isClosed()) {
                    throw new IllegalStateException("Cannot barrier a closed Vulkan texture view");
                }
                if (((VulkanGpuTextureViewAccessor) nativeView).shandy$getDevice() != device) {
                    throw new IllegalArgumentException("Barrier image belongs to a different Vulkan device");
                }
                int usage = texture.usage();
                if (barrier.oldLayout() == TextureBarrierPlanner.Layout.COLOR_ATTACHMENT_OPTIMAL
                        || barrier.oldLayout() == TextureBarrierPlanner.Layout.DEPTH_STENCIL_ATTACHMENT_OPTIMAL
                        || barrier.newLayout() == TextureBarrierPlanner.Layout.COLOR_ATTACHMENT_OPTIMAL
                        || barrier.newLayout() == TextureBarrierPlanner.Layout.DEPTH_STENCIL_ATTACHMENT_OPTIMAL) {
                    if ((usage & com.mojang.renderpearl.api.textures.GpuTexture.USAGE_RENDER_ATTACHMENT) == 0) {
                        throw new IllegalArgumentException("Attachment layout requires RENDER_ATTACHMENT texture usage");
                    }
                }
                if (barrier.oldLayout() == TextureBarrierPlanner.Layout.SHADER_READ_ONLY_OPTIMAL
                        || barrier.newLayout() == TextureBarrierPlanner.Layout.SHADER_READ_ONLY_OPTIMAL) {
                    if ((usage & com.mojang.renderpearl.api.textures.GpuTexture.USAGE_TEXTURE_BINDING) == 0) {
                        throw new IllegalArgumentException("Shader-read layout requires TEXTURE_BINDING texture usage");
                    }
                }
                if (barrier.oldLayout() == TextureBarrierPlanner.Layout.GENERAL
                        || barrier.newLayout() == TextureBarrierPlanner.Layout.GENERAL) {
                    if ((usage & VulkanStorageTextureUsage.MARKER) == 0) {
                        throw new IllegalArgumentException("GENERAL layout requires a Shandy Vulkan storage texture");
                    }
                }

                sourceStages |= stageMask(barrier.sourceStages());
                destinationStages |= stageMask(barrier.destinationStages());
                int aspect = texture.getFormat() == com.mojang.renderpearl.api.GpuFormat.D32_FLOAT
                        ? VK10.VK_IMAGE_ASPECT_DEPTH_BIT : VK10.VK_IMAGE_ASPECT_COLOR_BIT;
                VkImageSubresourceRange range = VkImageSubresourceRange.calloc(stack)
                        .aspectMask(aspect)
                        .baseMipLevel(nativeView.baseMipLevel())
                        .levelCount(nativeView.mipLevels())
                        .baseArrayLayer(0)
                        .layerCount(texture.getDepthOrLayers());
                nativeBarriers.get(index)
                        .sType$Default()
                        .srcAccessMask(accessMask(barrier.sourceAccess()))
                        .dstAccessMask(accessMask(barrier.destinationAccess()))
                        .oldLayout(layout(barrier.oldLayout()))
                        .newLayout(layout(barrier.newLayout()))
                        .srcQueueFamilyIndex(VK10.VK_QUEUE_FAMILY_IGNORED)
                        .dstQueueFamilyIndex(VK10.VK_QUEUE_FAMILY_IGNORED)
                        .image(texture.vkImage())
                        .subresourceRange(range);
            }
            var commandBuffer = encoder.allocateAndBeginTransientCommandBuffer();
            VK10.vkCmdPipelineBarrier(commandBuffer, sourceStages, destinationStages, 0,
                    null, null, nativeBarriers);
            encoder.execute(commandBuffer);
        }
    }

    private static int stageMask(List<TextureBarrierPlanner.PipelineStage> stages) {
        int mask = 0;
        for (var stage : stages) {
            mask |= switch (stage) {
                case TOP_OF_PIPE -> VK10.VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT;
                case VERTEX_SHADER -> VK10.VK_PIPELINE_STAGE_VERTEX_SHADER_BIT;
                case FRAGMENT_SHADER -> VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT;
                case COMPUTE_SHADER -> VK10.VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT;
                case COLOR_ATTACHMENT_OUTPUT -> VK10.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
                case EARLY_FRAGMENT_TESTS -> VK10.VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT;
                case LATE_FRAGMENT_TESTS -> VK10.VK_PIPELINE_STAGE_LATE_FRAGMENT_TESTS_BIT;
            };
        }
        return mask;
    }

    private static int accessMask(int access) {
        int mask = 0;
        if ((access & TextureBarrierPlanner.Access.SHADER_READ.bit()) != 0) mask |= VK10.VK_ACCESS_SHADER_READ_BIT;
        if ((access & TextureBarrierPlanner.Access.SHADER_WRITE.bit()) != 0) mask |= VK10.VK_ACCESS_SHADER_WRITE_BIT;
        if ((access & TextureBarrierPlanner.Access.COLOR_ATTACHMENT_READ.bit()) != 0) mask |= VK10.VK_ACCESS_COLOR_ATTACHMENT_READ_BIT;
        if ((access & TextureBarrierPlanner.Access.COLOR_ATTACHMENT_WRITE.bit()) != 0) mask |= VK10.VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
        if ((access & TextureBarrierPlanner.Access.DEPTH_STENCIL_ATTACHMENT_READ.bit()) != 0) mask |= VK10.VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_READ_BIT;
        if ((access & TextureBarrierPlanner.Access.DEPTH_STENCIL_ATTACHMENT_WRITE.bit()) != 0) mask |= VK10.VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT;
        return mask;
    }

    private static int layout(TextureBarrierPlanner.Layout layout) {
        return switch (layout) {
            case UNDEFINED -> VK10.VK_IMAGE_LAYOUT_UNDEFINED;
            case GENERAL -> VK10.VK_IMAGE_LAYOUT_GENERAL;
            case COLOR_ATTACHMENT_OPTIMAL -> VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
            case DEPTH_STENCIL_ATTACHMENT_OPTIMAL -> VK10.VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL;
            case SHADER_READ_ONLY_OPTIMAL -> VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
        };
    }
}
