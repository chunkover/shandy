package dev.chunkover.shandy.neoforge;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.Destroyable;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTextureView;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.GpuFormat;
import dev.chunkover.shandy.api.RenderResourceDescriptor;
import dev.chunkover.shandy.neoforge.mixin.VulkanGpuTextureViewAccessor;
import dev.chunkover.shandy.neoforge.mixin.VulkanGpuSamplerAccessor;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import dev.chunkover.shandy.api.ShaderBindingLayout;
import dev.chunkover.shandy.runtime.VulkanStorageBufferUsage;
import dev.chunkover.shandy.runtime.VulkanStorageTextureUsage;
import dev.chunkover.shandy.runtime.ResourceLease;
import dev.chunkover.shandy.runtime.NativeBufferResourceAccess;
import dev.chunkover.shandy.runtime.TextureResourceAccess;
import org.lwjgl.vulkan.VkDescriptorBufferInfo;
import org.lwjgl.vulkan.VkWriteDescriptorSet;
import org.lwjgl.vulkan.VkDescriptorImageInfo;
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
        set.ensureWritable();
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

    /** Writes a sampled-image descriptor (sampler is a separate binding). */
    public void writeSampledImage(SetHandle set, int binding, GpuTextureView view) {
        RenderSystem.assertOnRenderThread();
        ensureActive();
        Objects.requireNonNull(set, "set");
        Objects.requireNonNull(view, "view");
        if (set.ownerPool() != this) throw new IllegalArgumentException("Descriptor set belongs to a different pool");
        long setHandle = set.handle();
        set.ensureWritable();
        ShaderBindingLayout.Binding declaration = layout.binding(binding);
        if (declaration.kind() != ShaderBindingLayout.Kind.SAMPLED_TEXTURE) {
            throw new IllegalArgumentException("Binding " + binding + " is not a sampled texture");
        }
        if (!(view instanceof VulkanGpuTextureView nativeView)) {
            throw new IllegalArgumentException("Sampled image must be a RenderPearl VulkanGpuTextureView");
        }
        VulkanDevice viewDevice = ((VulkanGpuTextureViewAccessor) nativeView).shandy$getDevice();
        if (viewDevice != device) throw new IllegalArgumentException("Sampled image belongs to a different Vulkan device");
        if (view.isClosed() || view.texture().isClosed()) throw new IllegalStateException("Cannot bind a closed texture view");
        if ((view.texture().usage() & GpuTexture.USAGE_TEXTURE_BINDING) == 0) {
            throw new IllegalArgumentException("Sampled image requires TEXTURE_BINDING usage");
        }
        RenderResourceDescriptor.Format format = switch (view.texture().getFormat()) {
            case RGBA8_UNORM -> RenderResourceDescriptor.Format.RGBA8;
            case RGBA16_FLOAT -> RenderResourceDescriptor.Format.RGBA16F;
            case D32_FLOAT -> RenderResourceDescriptor.Format.DEPTH32F;
            default -> throw new UnsupportedOperationException("Unsupported sampled image format: " + view.texture().getFormat());
        };
        if (!declaration.textureFormats().contains(format)) {
            throw new IllegalArgumentException("Sampled image format " + format + " is not accepted by binding " + binding);
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorImageInfo.Buffer image = VkDescriptorImageInfo.calloc(1, stack)
                    .sampler(0L)
                    .imageView(nativeView.vkImageView())
                    .imageLayout(VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
            VkWriteDescriptorSet.Buffer write = VkWriteDescriptorSet.calloc(1, stack)
                    .sType$Default().dstSet(setHandle).dstBinding(binding).dstArrayElement(0)
                    .descriptorType(VK10.VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE).descriptorCount(1)
                    .pImageInfo(image);
            VK10.vkUpdateDescriptorSets(device.vkDevice(), write, null);
        }
    }

    /** Writes one storage-image descriptor in GENERAL layout. */
    public void writeStorageImage(SetHandle set, int binding, GpuTextureView view) {
        RenderSystem.assertOnRenderThread();
        ensureActive();
        Objects.requireNonNull(set, "set");
        Objects.requireNonNull(view, "view");
        if (set.ownerPool() != this) throw new IllegalArgumentException("Descriptor set belongs to a different pool");
        long setHandle = set.handle();
        set.ensureWritable();
        ShaderBindingLayout.Binding declaration = layout.binding(binding);
        if (declaration.kind() != ShaderBindingLayout.Kind.STORAGE_TEXTURE) {
            throw new IllegalArgumentException("Binding " + binding + " is not a storage texture");
        }
        if (!(view instanceof VulkanGpuTextureView nativeView)) {
            throw new IllegalArgumentException("Storage image must be a RenderPearl VulkanGpuTextureView");
        }
        VulkanDevice viewDevice = ((VulkanGpuTextureViewAccessor) nativeView).shandy$getDevice();
        if (viewDevice != device) throw new IllegalArgumentException("Storage image belongs to a different Vulkan device");
        if (view.isClosed() || view.texture().isClosed()) {
            throw new IllegalStateException("Cannot bind a closed storage image view");
        }
        if ((view.texture().usage() & VulkanStorageTextureUsage.MARKER) == 0) {
            throw new IllegalArgumentException("Storage image requires Shandy Vulkan STORAGE usage");
        }
        RenderResourceDescriptor.Format format = switch (view.texture().getFormat()) {
            case RGBA8_UNORM -> RenderResourceDescriptor.Format.RGBA8;
            case RGBA16_FLOAT -> RenderResourceDescriptor.Format.RGBA16F;
            default -> throw new UnsupportedOperationException(
                    "Unsupported storage image format: " + view.texture().getFormat());
        };
        if (!declaration.textureFormats().contains(format)) {
            throw new IllegalArgumentException("Storage image format " + format
                    + " is not accepted by binding " + binding);
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorImageInfo.Buffer image = VkDescriptorImageInfo.calloc(1, stack)
                    .sampler(VK10.VK_NULL_HANDLE)
                    .imageView(nativeView.vkImageView())
                    .imageLayout(VK10.VK_IMAGE_LAYOUT_GENERAL);
            VkWriteDescriptorSet.Buffer write = VkWriteDescriptorSet.calloc(1, stack)
                    .sType$Default().dstSet(setHandle).dstBinding(binding).dstArrayElement(0)
                    .descriptorType(VK10.VK_DESCRIPTOR_TYPE_STORAGE_IMAGE).descriptorCount(1)
                    .pImageInfo(image);
            VK10.vkUpdateDescriptorSets(device.vkDevice(), write, null);
        }
    }

    /** Writes one sampler descriptor. */
    public void writeSampler(SetHandle set, int binding, GpuSampler sampler) {
        RenderSystem.assertOnRenderThread();
        ensureActive();
        Objects.requireNonNull(set, "set");
        Objects.requireNonNull(sampler, "sampler");
        if (set.ownerPool() != this) throw new IllegalArgumentException("Descriptor set belongs to a different pool");
        long setHandle = set.handle();
        set.ensureWritable();
        ShaderBindingLayout.Binding declaration = layout.binding(binding);
        if (declaration.kind() != ShaderBindingLayout.Kind.SAMPLER) {
            throw new IllegalArgumentException("Binding " + binding + " is not a sampler");
        }
        if (!(sampler instanceof VulkanGpuSampler nativeSampler)) {
            throw new IllegalArgumentException("Sampler must be a RenderPearl VulkanGpuSampler");
        }
        VulkanDevice samplerDevice = ((VulkanGpuSamplerAccessor) nativeSampler).shandy$getDevice();
        if (samplerDevice != device) throw new IllegalArgumentException("Sampler belongs to a different Vulkan device");
        if (sampler.isClosed()) throw new IllegalStateException("Cannot bind a closed sampler");
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorImageInfo.Buffer image = VkDescriptorImageInfo.calloc(1, stack)
                    .sampler(nativeSampler.vkSampler())
                    .imageView(0L)
                    .imageLayout(VK10.VK_IMAGE_LAYOUT_UNDEFINED);
            VkWriteDescriptorSet.Buffer write = VkWriteDescriptorSet.calloc(1, stack)
                    .sType$Default().dstSet(setHandle).dstBinding(binding).dstArrayElement(0)
                    .descriptorType(VK10.VK_DESCRIPTOR_TYPE_SAMPLER).descriptorCount(1)
                    .pImageInfo(image);
            VK10.vkUpdateDescriptorSets(device.vkDevice(), write, null);
        }
    }

    /**
     * Writes a descriptor and transfers ownership of the supplied Shandy resource
     * lease to this descriptor set. The lease is released only after the set is
     * freed, including any in-flight dispatch references.
     */
    public void writeBuffer(SetHandle set, int binding, ResourceLease<?> resourceLease, long range) {
        Objects.requireNonNull(resourceLease, "resourceLease");
        Object value = resourceLease.value();
        Object nativeValue = value instanceof NativeBufferResourceAccess access
                ? access.nativeBuffer() : value;
        if (!(nativeValue instanceof GpuBuffer buffer)) {
            throw new IllegalArgumentException("Resource lease does not expose a RenderPearl GPU buffer");
        }
        writeBuffer(set, binding, buffer, range);
        set.retainResourceLease(resourceLease);
    }

    /** Transfers a Shandy resource lease to the descriptor set after writing a sampled image. */
    public void writeSampledImage(SetHandle set, int binding, ResourceLease<?> resourceLease) {
        Objects.requireNonNull(resourceLease, "resourceLease");
        Object value = resourceLease.value();
        Object nativeValue = value instanceof TextureResourceAccess access ? access.view() : value;
        if (!(nativeValue instanceof GpuTextureView view)) {
            throw new IllegalArgumentException("Resource lease does not expose a RenderPearl GPU texture view");
        }
        writeSampledImage(set, binding, view);
        set.retainResourceLease(resourceLease);
    }

    /** Transfers a Shandy resource lease to the descriptor set after writing a storage image. */
    public void writeStorageImage(SetHandle set, int binding, ResourceLease<?> resourceLease) {
        Objects.requireNonNull(resourceLease, "resourceLease");
        Object value = resourceLease.value();
        Object nativeValue = value instanceof TextureResourceAccess access ? access.view() : value;
        if (!(nativeValue instanceof GpuTextureView view)) {
            throw new IllegalArgumentException("Resource lease does not expose a RenderPearl GPU texture view");
        }
        writeStorageImage(set, binding, view);
        set.retainResourceLease(resourceLease);
    }

    /** Transfers a Shandy resource lease to the descriptor set after writing a sampler. */
    public void writeSampler(SetHandle set, int binding, ResourceLease<?> resourceLease) {
        Objects.requireNonNull(resourceLease, "resourceLease");
        Object value = resourceLease.value();
        if (!(value instanceof GpuSampler sampler)) {
            throw new IllegalArgumentException("Resource lease does not contain a GPU sampler");
        }
        writeSampler(set, binding, sampler);
        set.retainResourceLease(resourceLease);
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
        private int dispatchReferences;
        private boolean nativeFreed;
        private final java.util.List<AutoCloseable> resourceLeases = new java.util.ArrayList<>();

        private SetHandle(long set) {
            this.set = set;
        }

        private NeoForgeVulkanDescriptorPool ownerPool() {
            return NeoForgeVulkanDescriptorPool.this;
        }

        NeoForgeVulkanDescriptorSetLayout layoutIdentity() {
            return layout;
        }

        VulkanDevice deviceIdentity() {
            return device;
        }

        public long handle() {
            RenderSystem.assertOnRenderThread();
            ensureActive();
            if (setClosed.get()) throw new IllegalStateException("Vulkan descriptor set is closed");
            return set;
        }

        void ensureWritable() {
            RenderSystem.assertOnRenderThread();
            handle();
            if (dispatchReferences != 0) {
                throw new IllegalStateException("Cannot update a descriptor set while it is referenced by an in-flight dispatch");
            }
        }

        void retainForDispatch() {
            RenderSystem.assertOnRenderThread();
            handle();
            dispatchReferences = Math.incrementExact(dispatchReferences);
        }

        void releaseFromDispatch() {
            RenderSystem.assertOnRenderThread();
            if (dispatchReferences <= 0) {
                throw new IllegalStateException("Descriptor-set dispatch reference underflow");
            }
            dispatchReferences--;
            if (dispatchReferences == 0 && setClosed.get()) {
                freeNativeSet();
            }
        }

        private void freeNativeSet() {
            if (nativeFreed) return;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                int result = VK10.vkFreeDescriptorSets(
                        device.vkDevice(), handle, stack.longs(set));
                if (result != VK10.VK_SUCCESS) {
                    throw new IllegalStateException("vkFreeDescriptorSets failed with VkResult " + result);
                }
                nativeFreed = true;
                allocatedSets--;
            }
            Throwable failure = null;
            for (int i = resourceLeases.size() - 1; i >= 0; i--) {
                try {
                    resourceLeases.get(i).close();
                } catch (Exception | Error cleanupFailure) {
                    if (failure == null) failure = cleanupFailure;
                    else if (failure != cleanupFailure) failure.addSuppressed(cleanupFailure);
                }
            }
            resourceLeases.clear();
            if (failure instanceof RuntimeException runtimeFailure) throw runtimeFailure;
            if (failure instanceof Error errorFailure) throw errorFailure;
            if (failure instanceof Exception exceptionFailure) {
                throw new IllegalStateException("Failed to release descriptor resource lease", exceptionFailure);
            }
        }

        void retainResourceLease(AutoCloseable lease) {
            RenderSystem.assertOnRenderThread();
            ensureActive();
            if (nativeFreed || setClosed.get()) {
                throw new IllegalStateException("Cannot attach a resource lease to a closed descriptor set");
            }
            if (dispatchReferences != 0) {
                throw new IllegalStateException("Cannot attach a resource lease while dispatch is in flight");
            }
            resourceLeases.add(Objects.requireNonNull(lease, "lease"));
        }

        @Override
        public void close() {
            RenderSystem.assertOnRenderThread();
            if (nativeFreed) return;
            ensureActive();
            setClosed.set(true);
            if (dispatchReferences == 0) {
                freeNativeSet();
            }
        }
    }
}
