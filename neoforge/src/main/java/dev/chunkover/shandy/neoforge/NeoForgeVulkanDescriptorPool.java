package dev.chunkover.shandy.neoforge;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import dev.chunkover.shandy.api.ShaderBindingLayout;
import dev.chunkover.shandy.runtime.VulkanStorageBufferUsage;
import org.lwjgl.vulkan.VkDescriptorBufferInfo;
import org.lwjgl.vulkan.VkWriteDescriptorSet;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VkDescriptorPoolCreateInfo;
import org.lwjgl.vulkan.VkDescriptorPoolSize;
import org.lwjgl.vulkan.VkDescriptorSetAllocateInfo;

import java.nio.LongBuffer;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Owns a Vulkan descriptor pool sized for repeated allocations of one Shandy
 * descriptor-set layout. The pool owns every set allocated from it.
 */
public final class NeoForgeVulkanDescriptorPool implements AutoCloseable {
    private final VulkanDevice device;
    private final NeoForgeVulkanDescriptorSetLayout layout;
    private final long handle;
    private final int maxSets;
    private final AtomicBoolean closed = new AtomicBoolean();
    private int allocatedSets;

    private NeoForgeVulkanDescriptorPool(VulkanDevice device,
            NeoForgeVulkanDescriptorSetLayout layout, long handle, int maxSets) {
        this.device = device;
        this.layout = layout;
        this.handle = handle;
        this.maxSets = maxSets;
    }

    public static NeoForgeVulkanDescriptorPool create(
            NeoForgeVulkanDescriptorSetLayout layout, int maxSets) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(layout, "layout");
        if (maxSets <= 0) throw new IllegalArgumentException("maxSets must be positive");
        VulkanDevice device = NeoForgeVulkanDeviceAccess.activeDevice().orElseThrow(
                () -> new UnsupportedOperationException("Descriptor pools require active Vulkan"));
        long layoutHandle = layout.handle();
        layout.retainPool();
        boolean retained = true;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            Map<Integer, Integer> counts = layout.descriptorCounts();
            VkDescriptorPoolSize.Buffer sizes = VkDescriptorPoolSize.calloc(counts.size(), stack);
            int index = 0;
            for (Map.Entry<Integer, Integer> entry : counts.entrySet()) {
                sizes.get(index++)
                        .type(entry.getKey())
                        .descriptorCount(Math.multiplyExact(entry.getValue(), maxSets));
            }
            VkDescriptorPoolCreateInfo info = VkDescriptorPoolCreateInfo.calloc(stack)
                    .sType$Default()
                    .flags(VK10.VK_DESCRIPTOR_POOL_CREATE_FREE_DESCRIPTOR_SET_BIT)
                    .maxSets(maxSets)
                    .pPoolSizes(sizes);
            LongBuffer output = stack.mallocLong(1);
            int result = VK10.vkCreateDescriptorPool(device.vkDevice(), info, null, output);
            if (result != VK10.VK_SUCCESS) {
                throw new IllegalStateException("vkCreateDescriptorPool failed with VkResult " + result);
            }
            return new NeoForgeVulkanDescriptorPool(device, layout, output.get(0), maxSets);
        } catch (RuntimeException | Error failure) {
            if (retained) layout.releasePool();
            throw failure;
        }
    }

    public SetHandle allocateSet() {
        RenderSystem.assertOnRenderThread();
        ensureActive();
        if (allocatedSets >= maxSets) {
            throw new IllegalStateException("Descriptor pool exhausted (maxSets=" + maxSets + ")");
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorSetAllocateInfo info = VkDescriptorSetAllocateInfo.calloc(stack)
                    .sType$Default()
                    .descriptorPool(handle)
                    .pSetLayouts(stack.longs(layout.handle()));
            LongBuffer output = stack.mallocLong(1);
            int result = VK10.vkAllocateDescriptorSets(device.vkDevice(), info, output);
            if (result != VK10.VK_SUCCESS) {
                throw new IllegalStateException("vkAllocateDescriptorSets failed with VkResult " + result);
            }
            allocatedSets++;
            return new SetHandle(output.get(0));
        }
    }

    /** Writes one uniform or storage buffer descriptor at array element zero. */
    public void writeBuffer(SetHandle set, int binding, GpuBuffer buffer, long range) {
        RenderSystem.assertOnRenderThread();
        ensureActive();
        Objects.requireNonNull(set, "set");
        Objects.requireNonNull(buffer, "buffer");
        if (set.ownerPool() != this) throw new IllegalArgumentException("Descriptor set belongs to a different pool");
        long setHandle = set.handle();
        ShaderBindingLayout.Binding declaration = layout.binding(binding);
        int type = NeoForgeVulkanDescriptorSetLayout.descriptorType(declaration.kind());
        if (type != VK10.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER
                && type != VK10.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER) {
            throw new IllegalArgumentException("Binding " + binding + " is not a buffer descriptor");
        }
        if (!(buffer instanceof VulkanGpuBuffer nativeBuffer)) {
            throw new IllegalArgumentException("Descriptor buffer must be a RenderPearl VulkanGpuBuffer");
        }
        if (buffer.isClosed()) throw new IllegalStateException("Cannot bind a closed GPU buffer");
        if (range <= 0 || range > buffer.size() || range < declaration.minBindingSize()) {
            throw new IllegalArgumentException("Descriptor range must be within buffer size and meet minBindingSize");
        }
        if (type == VK10.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER
                && (buffer.usage() & GpuBuffer.USAGE_UNIFORM) == 0) {
            throw new IllegalArgumentException("Uniform descriptor requires UNIFORM buffer usage");
        }
        if (type == VK10.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER
                && (buffer.usage() & VulkanStorageBufferUsage.MARKER) == 0) {
            throw new IllegalArgumentException("Storage descriptor requires a Shandy Vulkan storage buffer");
        }
        // Offset zero is valid for every Vulkan buffer descriptor alignment.
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorBufferInfo.Buffer bufferInfo = VkDescriptorBufferInfo.calloc(1, stack)
                    .buffer(nativeBuffer.vkBuffer())
                    .offset(0L)
                    .range(range);
            VkWriteDescriptorSet.Buffer write = VkWriteDescriptorSet.calloc(1, stack)
                    .sType$Default()
                    .dstSet(setHandle)
                    .dstBinding(binding)
                    .dstArrayElement(0)
                    .descriptorType(type)
                    .descriptorCount(1)
                    .pBufferInfo(bufferInfo);
            VK10.vkUpdateDescriptorSets(device.vkDevice(), write, null);
        }
    }

    public int allocatedSetCount() {
        RenderSystem.assertOnRenderThread();
        ensureActive();
        return allocatedSets;
    }

    private void ensureActive() {
        if (closed.get()) throw new IllegalStateException("Vulkan descriptor pool is closed");
        if (NeoForgeVulkanDeviceAccess.activeDevice().orElse(null) != device) {
            throw new IllegalStateException("Vulkan descriptor pool belongs to an inactive device");
        }
    }

    @Override
    public void close() {
        RenderSystem.assertOnRenderThread();
        if (closed.get()) return;
        ensureActive();
        if (allocatedSets != 0) {
            throw new IllegalStateException("Close all descriptor sets before closing their pool");
        }
        if (closed.compareAndSet(false, true)) {
            VK10.vkDestroyDescriptorPool(device.vkDevice(), handle, null);
            layout.releasePool();
        }
    }

    public final class SetHandle implements AutoCloseable {
        private final long set;
        private final AtomicBoolean setClosed = new AtomicBoolean();

        private SetHandle(long set) {
            this.set = set;
        }

        private NeoForgeVulkanDescriptorPool ownerPool() {
            return NeoForgeVulkanDescriptorPool.this;
        }

        public long handle() {
            RenderSystem.assertOnRenderThread();
            ensureActive();
            if (setClosed.get()) throw new IllegalStateException("Vulkan descriptor set is closed");
            return set;
        }

        @Override
        public void close() {
            RenderSystem.assertOnRenderThread();
            if (setClosed.get()) return;
            ensureActive();
            if (setClosed.compareAndSet(false, true)) {
                try (MemoryStack stack = MemoryStack.stackPush()) {
                    int result = VK10.vkFreeDescriptorSets(
                            device.vkDevice(), handle, stack.longs(set));
                    if (result != VK10.VK_SUCCESS) {
                        setClosed.set(false);
                        throw new IllegalStateException("vkFreeDescriptorSets failed with VkResult " + result);
                    }
                    allocatedSets--;
                }
            }
        }
    }
}
