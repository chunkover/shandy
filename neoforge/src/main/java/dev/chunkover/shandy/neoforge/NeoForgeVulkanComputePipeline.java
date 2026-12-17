package dev.chunkover.shandy.neoforge;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VkComputePipelineCreateInfo;
import org.lwjgl.vulkan.VkPipelineLayoutCreateInfo;
import org.lwjgl.vulkan.VkPipelineShaderStageCreateInfo;
import org.lwjgl.vulkan.VkShaderModuleCreateInfo;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Owns a native Vulkan compute pipeline created from caller-supplied SPIR-V.
 *
 * <p>This class deliberately does not record dispatches or submit command
 * buffers. The pipeline and its descriptor-set layouts remain alive until this
 * object is closed.</p>
 */
public final class NeoForgeVulkanComputePipeline implements AutoCloseable {
    private static final int SPIRV_MAGIC = 0x07230203;

    private final VulkanDevice device;
    private final long pipelineLayout;
    private final long pipeline;
    private final List<NeoForgeVulkanDescriptorSetLayout> setLayouts;
    private final AtomicBoolean closed = new AtomicBoolean();

    private NeoForgeVulkanComputePipeline(VulkanDevice device, long pipelineLayout,
            long pipeline, List<NeoForgeVulkanDescriptorSetLayout> setLayouts) {
        this.device = device;
        this.pipelineLayout = pipelineLayout;
        this.pipeline = pipeline;
        this.setLayouts = List.copyOf(setLayouts);
    }

    /**
     * Creates a compute pipeline from SPIR-V words. Descriptor layouts must be
     * supplied in ascending, contiguous set order starting at group zero.
     */
    public static NeoForgeVulkanComputePipeline create(
            ByteBuffer spirv,
            List<NeoForgeVulkanDescriptorSetLayout> descriptorLayouts) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(spirv, "spirv");
        Objects.requireNonNull(descriptorLayouts, "descriptorLayouts");
        VulkanDevice device = NeoForgeVulkanDeviceAccess.activeDevice().orElseThrow(
                () -> new UnsupportedOperationException("Compute pipelines require active Vulkan"));

        ByteBuffer code = spirv.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        if (!code.isDirect()) {
            throw new IllegalArgumentException("SPIR-V data must be a direct ByteBuffer");
        }
        if (code.remaining() < 20 || (code.remaining() & 3) != 0) {
            throw new IllegalArgumentException("SPIR-V must contain a five-word header and whole 32-bit words");
        }
        if (code.getInt(code.position()) != SPIRV_MAGIC) {
            throw new IllegalArgumentException("Invalid SPIR-V magic number or byte order");
        }

        List<NeoForgeVulkanDescriptorSetLayout> layouts = List.copyOf(descriptorLayouts);
        for (int i = 0; i < layouts.size(); i++) {
            NeoForgeVulkanDescriptorSetLayout layout = Objects.requireNonNull(layouts.get(i), "descriptor layout");
            if (layout.group() != i) {
                throw new IllegalArgumentException("Descriptor set layouts must cover groups 0..N-1 in order");
            }
            if (layout.deviceIdentity() != device) {
                throw new IllegalArgumentException("Descriptor set layout belongs to a different Vulkan device");
            }
            if (!layout.supportsComputeStage()) {
                throw new IllegalArgumentException("Every binding in a compute pipeline layout must include COMPUTE visibility");
            }
        }

        List<NeoForgeVulkanDescriptorSetLayout> retained = new ArrayList<>();
        long shaderModule = VK10.VK_NULL_HANDLE;
        long nativePipelineLayout = VK10.VK_NULL_HANDLE;
        long nativePipeline = VK10.VK_NULL_HANDLE;
        try {
            for (NeoForgeVulkanDescriptorSetLayout layout : layouts) {
                layout.retainPipeline();
                retained.add(layout);
            }

            try (MemoryStack stack = MemoryStack.stackPush()) {
                ByteBuffer nativeCode = stack.malloc(code.remaining());
                nativeCode.put(code).flip();

                VkShaderModuleCreateInfo shaderInfo = VkShaderModuleCreateInfo.calloc(stack)
                        .sType$Default()
                        .pCode(nativeCode);
                LongBuffer shaderOutput = stack.mallocLong(1);
                int shaderResult = VK10.vkCreateShaderModule(device.vkDevice(), shaderInfo, null, shaderOutput);
                if (shaderResult != VK10.VK_SUCCESS) {
                    throw new IllegalStateException("vkCreateShaderModule failed with VkResult " + shaderResult);
                }
                shaderModule = shaderOutput.get(0);

                LongBuffer setHandles = stack.mallocLong(layouts.size());
                for (NeoForgeVulkanDescriptorSetLayout layout : layouts) {
                    setHandles.put(layout.handle());
                }
                setHandles.flip();
                VkPipelineLayoutCreateInfo layoutInfo = VkPipelineLayoutCreateInfo.calloc(stack)
                        .sType$Default()
                        .pSetLayouts(setHandles);
                LongBuffer layoutOutput = stack.mallocLong(1);
                int layoutResult = VK10.vkCreatePipelineLayout(device.vkDevice(), layoutInfo, null, layoutOutput);
                if (layoutResult != VK10.VK_SUCCESS) {
                    throw new IllegalStateException("vkCreatePipelineLayout failed with VkResult " + layoutResult);
                }
                nativePipelineLayout = layoutOutput.get(0);

                VkPipelineShaderStageCreateInfo stage = VkPipelineShaderStageCreateInfo.calloc(stack)
                        .sType$Default()
                        .stage(VK10.VK_SHADER_STAGE_COMPUTE_BIT)
                        .module(shaderModule)
                        .pName(stack.UTF8("main"));
                VkComputePipelineCreateInfo.Buffer pipelineInfo =
                        VkComputePipelineCreateInfo.calloc(1, stack);
                pipelineInfo.get(0).sType$Default().stage(stage).layout(nativePipelineLayout);
                LongBuffer pipelineOutput = stack.mallocLong(1);
                int pipelineResult = VK10.vkCreateComputePipelines(
                        device.vkDevice(), VK10.VK_NULL_HANDLE, pipelineInfo, null, pipelineOutput);
                if (pipelineResult != VK10.VK_SUCCESS) {
                    throw new IllegalStateException("vkCreateComputePipelines failed with VkResult " + pipelineResult);
                }
                nativePipeline = pipelineOutput.get(0);
            }

            return new NeoForgeVulkanComputePipeline(device, nativePipelineLayout, nativePipeline, layouts);
        } catch (RuntimeException | Error failure) {
            if (nativePipeline != VK10.VK_NULL_HANDLE) {
                VK10.vkDestroyPipeline(device.vkDevice(), nativePipeline, null);
            }
            if (nativePipelineLayout != VK10.VK_NULL_HANDLE) {
                VK10.vkDestroyPipelineLayout(device.vkDevice(), nativePipelineLayout, null);
            }
            for (int i = retained.size() - 1; i >= 0; i--) {
                retained.get(i).releasePipeline();
            }
            throw failure;
        } finally {
            if (shaderModule != VK10.VK_NULL_HANDLE) {
                VK10.vkDestroyShaderModule(device.vkDevice(), shaderModule, null);
            }
        }
    }

    public long handle() {
        ensureActive();
        return pipeline;
    }

    public long pipelineLayout() {
        ensureActive();
        return pipelineLayout;
    }

    private void ensureActive() {
        RenderSystem.assertOnRenderThread();
        if (closed.get()) throw new IllegalStateException("Vulkan compute pipeline is closed");
        if (NeoForgeVulkanDeviceAccess.activeDevice().orElse(null) != device) {
            throw new IllegalStateException("Vulkan compute pipeline belongs to an inactive device");
        }
    }

    @Override
    public void close() {
        RenderSystem.assertOnRenderThread();
        if (closed.get()) return;
        ensureActive();
        if (closed.compareAndSet(false, true)) {
            VK10.vkDestroyPipeline(device.vkDevice(), pipeline, null);
            VK10.vkDestroyPipelineLayout(device.vkDevice(), pipelineLayout, null);
            for (int i = setLayouts.size() - 1; i >= 0; i--) {
                setLayouts.get(i).releasePipeline();
            }
        }
    }
}
