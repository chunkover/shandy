package dev.chunkover.shandy.neoforge;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import dev.chunkover.shandy.api.ShaderBindingLayout;
import dev.chunkover.shandy.api.ShaderStage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VkDescriptorSetLayoutBinding;
import org.lwjgl.vulkan.VkDescriptorSetLayoutCreateInfo;

import java.nio.LongBuffer;
import java.util.Objects;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Owns one native Vulkan descriptor-set layout for a single Shandy binding group.
 *
 * <p>This object creates only the layout. Descriptor pools, descriptor writes,
 * compute pipelines, and dispatch remain separate capabilities.</p>
 */
public final class NeoForgeVulkanDescriptorSetLayout implements AutoCloseable {
    private final VulkanDevice device;
    private final long handle;
    private final int group;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicInteger poolReferences = new AtomicInteger();
    private final AtomicInteger pipelineReferences = new AtomicInteger();
    private final Map<Integer, Integer> descriptorCounts;
    private final Map<Integer, ShaderBindingLayout.Binding> bindings;

    private NeoForgeVulkanDescriptorSetLayout(VulkanDevice device, long handle, int group,
            Map<Integer, Integer> descriptorCounts,
            Map<Integer, ShaderBindingLayout.Binding> bindings) {
        this.device = device;
        this.handle = handle;
        this.group = group;
        this.descriptorCounts = Map.copyOf(descriptorCounts);
        this.bindings = Map.copyOf(bindings);
    }

    public static NeoForgeVulkanDescriptorSetLayout create(ShaderBindingLayout layout, int group) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(layout, "layout");
        if (group < 0) throw new IllegalArgumentException("Descriptor group must be non-negative");
        VulkanDevice device = NeoForgeVulkanDeviceAccess.activeDevice().orElseThrow(
                () -> new UnsupportedOperationException("Native descriptor layouts require active Vulkan"));
        var bindings = layout.bindings().stream().filter(binding -> binding.group() == group).toList();
        if (bindings.isEmpty()) {
            throw new IllegalArgumentException("No shader bindings declared for descriptor group " + group);
        }
        Map<Integer, Integer> descriptorCounts = new LinkedHashMap<>();
        Map<Integer, ShaderBindingLayout.Binding> bindingsByIndex = new LinkedHashMap<>();
        for (ShaderBindingLayout.Binding binding : bindings) {
            bindingsByIndex.put(binding.binding(), binding);
            descriptorCounts.merge(descriptorType(binding.kind()), 1, Math::addExact);
        }

        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorSetLayoutBinding.Buffer nativeBindings =
                    VkDescriptorSetLayoutBinding.calloc(bindings.size(), stack);
            for (int index = 0; index < bindings.size(); index++) {
                ShaderBindingLayout.Binding binding = bindings.get(index);
                nativeBindings.get(index)
                        .binding(binding.binding())
                        .descriptorType(descriptorType(binding.kind()))
                        .descriptorCount(1)
                        .stageFlags(stageFlags(binding.visibility()));
            }
            VkDescriptorSetLayoutCreateInfo createInfo = VkDescriptorSetLayoutCreateInfo.calloc(stack)
                    .sType$Default()
                    .pBindings(nativeBindings);
            LongBuffer output = stack.mallocLong(1);
            int result = VK10.vkCreateDescriptorSetLayout(device.vkDevice(), createInfo, null, output);
            if (result != VK10.VK_SUCCESS) {
                throw new IllegalStateException("vkCreateDescriptorSetLayout failed with VkResult " + result);
            }
            return new NeoForgeVulkanDescriptorSetLayout(device, output.get(0), group, descriptorCounts, bindingsByIndex);
        }
    }

    static int descriptorType(ShaderBindingLayout.Kind kind) {
        return switch (kind) {
            case UNIFORM_BUFFER -> VK10.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER;
            case STORAGE_BUFFER -> VK10.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
            case SAMPLED_TEXTURE -> VK10.VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE;
            case STORAGE_TEXTURE -> VK10.VK_DESCRIPTOR_TYPE_STORAGE_IMAGE;
            case SAMPLER -> VK10.VK_DESCRIPTOR_TYPE_SAMPLER;
        };
    }

    private static int stageFlags(java.util.Set<ShaderStage> stages) {
        int flags = 0;
        for (ShaderStage stage : stages) {
            flags |= switch (stage) {
                case VERTEX -> VK10.VK_SHADER_STAGE_VERTEX_BIT;
                case FRAGMENT -> VK10.VK_SHADER_STAGE_FRAGMENT_BIT;
                case COMPUTE -> VK10.VK_SHADER_STAGE_COMPUTE_BIT;
            };
        }
        return flags;
    }

    public long handle() {
        if (closed.get()) throw new IllegalStateException("Vulkan descriptor-set layout is closed");
        RenderSystem.assertOnRenderThread();
        if (NeoForgeVulkanDeviceAccess.activeDevice().orElse(null) != device) {
            throw new IllegalStateException("Vulkan descriptor-set layout belongs to an inactive device");
        }
        return handle;
    }

    public int group() {
        return group;
    }

    VulkanDevice deviceIdentity() { return device; }

    boolean supportsComputeStage() {
        return bindings.values().stream()
                .allMatch(binding -> binding.visibility().contains(ShaderStage.COMPUTE));
    }

    void retainPipeline() {
        RenderSystem.assertOnRenderThread();
        handle();
        pipelineReferences.incrementAndGet();
    }

    void releasePipeline() {
        RenderSystem.assertOnRenderThread();
        int remaining = pipelineReferences.decrementAndGet();
        if (remaining < 0) throw new IllegalStateException("Descriptor layout pipeline reference underflow");
    }

    Map<Integer, Integer> descriptorCounts() {
        return descriptorCounts;
    }

    java.util.Collection<ShaderBindingLayout.Binding> bindings() {
        return bindings.values();
    }

    ShaderBindingLayout.Binding binding(int binding) {
        ShaderBindingLayout.Binding result = bindings.get(binding);
        if (result == null) throw new IllegalArgumentException("Binding " + binding + " is not in descriptor group " + group);
        return result;
    }

    void retainPool() {
        RenderSystem.assertOnRenderThread();
        if (closed.get()) throw new IllegalStateException("Vulkan descriptor-set layout is closed");
        poolReferences.incrementAndGet();
    }

    void releasePool() {
        RenderSystem.assertOnRenderThread();
        int remaining = poolReferences.decrementAndGet();
        if (remaining < 0) throw new IllegalStateException("Descriptor layout pool reference underflow");
    }

    @Override
    public void close() {
        RenderSystem.assertOnRenderThread();
        if (closed.get()) return;
        if (poolReferences.get() != 0 || pipelineReferences.get() != 0) {
            throw new IllegalStateException("Cannot close descriptor-set layout while descriptor pools or compute pipelines are alive");
        }
        if (NeoForgeVulkanDeviceAccess.activeDevice().orElse(null) != device) {
            throw new IllegalStateException(
                    "Cannot destroy Vulkan descriptor-set layout after its owning device became inactive");
        }
        if (closed.compareAndSet(false, true)) {
            VK10.vkDestroyDescriptorSetLayout(device.vkDevice(), handle, null);
        }
    }
}
