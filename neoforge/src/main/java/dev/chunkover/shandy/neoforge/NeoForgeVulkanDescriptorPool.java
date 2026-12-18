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
import org.lwjgl.vulkan.VK11;
import org.lwjgl.vulkan.VkDescriptorPoolCreateInfo;
import org.lwjgl.vulkan.VkDescriptorPoolSize;
import org.lwjgl.vulkan.VkDescriptorSetAllocateInfo;

import java.nio.LongBuffer;
import java.util.Map;
import java.util.BitSet;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Owns a Vulkan descriptor-pool family for one Shandy descriptor-set layout.
 * When a native pool reaches its set capacity, the root transparently creates
 * another pool with the same layout. The root owns every overflow pool and set.
 */
public final class NeoForgeVulkanDescriptorPool implements AutoCloseable {
    private final VulkanDevice device;
    private final NeoForgeVulkanDescriptorSetLayout layout;
    private final long handle;
    private final int maxSets;
    private final NeoForgeVulkanDescriptorPool rootPool;
    private final java.util.List<NeoForgeVulkanDescriptorPool> overflowPools = new java.util.ArrayList<>();
    private final AtomicBoolean closed = new AtomicBoolean();
    private int allocatedSets;

    private NeoForgeVulkanDescriptorPool(VulkanDevice device,
            NeoForgeVulkanDescriptorSetLayout layout, long handle, int maxSets,
            NeoForgeVulkanDescriptorPool rootPool) {
        this.device = device;
        this.layout = layout;
        this.handle = handle;
        this.maxSets = maxSets;
        this.rootPool = rootPool == null ? this : rootPool;
    }

    public static NeoForgeVulkanDescriptorPool create(
            NeoForgeVulkanDescriptorSetLayout layout, int maxSets) {
        return create(layout, maxSets, null);
    }

    private static NeoForgeVulkanDescriptorPool create(
            NeoForgeVulkanDescriptorSetLayout layout, int maxSets, NeoForgeVulkanDescriptorPool rootPool) {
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
            return new NeoForgeVulkanDescriptorPool(device, layout, output.get(0), maxSets, rootPool);
        } catch (RuntimeException | Error failure) {
            if (retained) layout.releasePool();
            throw failure;
        }
    }

    /** Allocates a set, creating an overflow native pool when necessary. */
    public SetHandle allocateSet() {
        RenderSystem.assertOnRenderThread();
        ensureActive();
        if (this != rootPool) return rootPool.allocateSet();

        SetHandle set = tryAllocateNativeSet();
        if (set != null) return set;

        for (NeoForgeVulkanDescriptorPool pool : overflowPools) {
            set = pool.tryAllocateNativeSet();
            if (set != null) return set;
        }

        NeoForgeVulkanDescriptorPool overflow = create(layout, maxSets, this);
        try {
            set = overflow.tryAllocateNativeSet();
            if (set == null) {
                throw new IllegalStateException("New Vulkan descriptor pool could not allocate its first set");
            }
            overflowPools.add(overflow);
            return set;
        } catch (RuntimeException | Error failure) {
            try {
                overflow.destroyNativePool();
            } catch (RuntimeException | Error cleanupFailure) {
                if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    /**
     * Returns null only for Vulkan pool-capacity/fragmentation results. Other
     * native failures remain visible to the caller.
     */
    private SetHandle tryAllocateNativeSet() {
        RenderSystem.assertOnRenderThread();
        ensureActive();
        if (allocatedSets >= maxSets) return null;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorSetAllocateInfo info = VkDescriptorSetAllocateInfo.calloc(stack)
                    .sType$Default()
                    .descriptorPool(handle)
                    .pSetLayouts(stack.longs(layout.handle()));
            LongBuffer output = stack.mallocLong(1);
            int result = VK10.vkAllocateDescriptorSets(device.vkDevice(), info, output);
            if (result == VK11.VK_ERROR_OUT_OF_POOL_MEMORY
                    || result == VK10.VK_ERROR_FRAGMENTED_POOL) {
                return null;
            }
            if (result != VK10.VK_SUCCESS) {
                throw new IllegalStateException("vkAllocateDescriptorSets failed with VkResult " + result);
            }
            allocatedSets++;
            return new SetHandle(output.get(0));
        }
    }

    /** Writes one uniform or storage buffer descriptor at array element zero. */
    public void writeBuffer(SetHandle set, int binding, GpuBuffer buffer, long range) {
        writeBuffer(set, binding, buffer, range, true);
    }

    private void writeBuffer(SetHandle set, int binding, GpuBuffer buffer, long range, boolean clearPreviousLease) {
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
            set.markWritten(binding);
            if (clearPreviousLease) throwLeaseCleanupFailure(set.clearResourceLease(binding));
        }
    }

    /** Writes a sampled-image descriptor (sampler is a separate binding). */
    public void writeSampledImage(SetHandle set, int binding, GpuTextureView view) {
        writeSampledImage(set, binding, view, true);
    }

    private void writeSampledImage(SetHandle set, int binding, GpuTextureView view, boolean clearPreviousLease) {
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
            set.markWritten(binding);
            if (clearPreviousLease) throwLeaseCleanupFailure(set.clearResourceLease(binding));
        }
    }

    /** Writes one storage-image descriptor in GENERAL layout. */
    public void writeStorageImage(SetHandle set, int binding, GpuTextureView view) {
        writeStorageImage(set, binding, view, true);
    }

    private void writeStorageImage(SetHandle set, int binding, GpuTextureView view, boolean clearPreviousLease) {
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
            set.markWritten(binding);
            if (clearPreviousLease) throwLeaseCleanupFailure(set.clearResourceLease(binding));
        }
    }

    /** Writes one sampler descriptor. */
    public void writeSampler(SetHandle set, int binding, GpuSampler sampler) {
        writeSampler(set, binding, sampler, true);
    }

    private void writeSampler(SetHandle set, int binding, GpuSampler sampler, boolean clearPreviousLease) {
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
            set.markWritten(binding);
            if (clearPreviousLease) throwLeaseCleanupFailure(set.clearResourceLease(binding));
        }
    }

    /**
     * Writes a descriptor and transfers ownership of the supplied Shandy resource
     * lease to this descriptor set. The lease is released only after the set is
     * freed, including any in-flight dispatch references.
     */
    public void writeBuffer(SetHandle set, int binding, ResourceLease<?> resourceLease, long range) {
        Objects.requireNonNull(resourceLease, "resourceLease");
        writeWithLease(set, binding, resourceLease, () -> {
            Object value = resourceLease.value();
            Object nativeValue = value instanceof NativeBufferResourceAccess access
                    ? access.nativeBuffer() : value;
            if (!(nativeValue instanceof GpuBuffer buffer)) {
                throw new IllegalArgumentException("Resource lease does not expose a RenderPearl GPU buffer");
            }
            writeBuffer(set, binding, buffer, range, false);
        });
    }

    /** Transfers a Shandy resource lease to the descriptor set after writing a sampled image. */
    public void writeSampledImage(SetHandle set, int binding, ResourceLease<?> resourceLease) {
        Objects.requireNonNull(resourceLease, "resourceLease");
        writeWithLease(set, binding, resourceLease, () -> {
            Object value = resourceLease.value();
            Object nativeValue = value instanceof TextureResourceAccess access ? access.view() : value;
            if (!(nativeValue instanceof GpuTextureView view)) {
                throw new IllegalArgumentException("Resource lease does not expose a RenderPearl GPU texture view");
            }
            writeSampledImage(set, binding, view, false);
        });
    }

    /** Transfers a Shandy resource lease to the descriptor set after writing a storage image. */
    public void writeStorageImage(SetHandle set, int binding, ResourceLease<?> resourceLease) {
        Objects.requireNonNull(resourceLease, "resourceLease");
        writeWithLease(set, binding, resourceLease, () -> {
            Object value = resourceLease.value();
            Object nativeValue = value instanceof TextureResourceAccess access ? access.view() : value;
            if (!(nativeValue instanceof GpuTextureView view)) {
                throw new IllegalArgumentException("Resource lease does not expose a RenderPearl GPU texture view");
            }
            writeStorageImage(set, binding, view, false);
        });
    }

    /** Transfers a Shandy resource lease to the descriptor set after writing a sampler. */
    public void writeSampler(SetHandle set, int binding, ResourceLease<?> resourceLease) {
        Objects.requireNonNull(resourceLease, "resourceLease");
        writeWithLease(set, binding, resourceLease, () -> {
            Object value = resourceLease.value();
            if (!(value instanceof GpuSampler sampler)) {
                throw new IllegalArgumentException("Resource lease does not contain a GPU sampler");
            }
            writeSampler(set, binding, sampler, false);
        });
    }


    private static void writeWithLease(SetHandle set, int binding, ResourceLease<?> resourceLease, Runnable write) {
        Objects.requireNonNull(set, "set");
        Objects.requireNonNull(resourceLease, "resourceLease");
        Objects.requireNonNull(write, "write");
        try {
            write.run();
        } catch (RuntimeException | Error failure) {
            try {
                resourceLease.close();
            } catch (RuntimeException | Error cleanupFailure) {
                if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
        // Ownership transfers only after the native descriptor update succeeds.
        // If the set rejects the transfer before installing it, release the incoming lease.
        // Cleanup of the previous lease cannot roll back the already-published descriptor.
        final Throwable cleanupFailure;
        try {
            cleanupFailure = set.replaceResourceLease(binding, resourceLease);
        } catch (RuntimeException | Error transferFailure) {
            try {
                resourceLease.close();
            } catch (RuntimeException | Error cleanupError) {
                if (cleanupError != transferFailure) transferFailure.addSuppressed(cleanupError);
            }
            throw transferFailure;
        }
        throwLeaseCleanupFailure(cleanupFailure);
    }

    private static void throwLeaseCleanupFailure(Throwable failure) {
        if (failure == null) return;
        if (failure instanceof RuntimeException runtimeFailure) throw runtimeFailure;
        if (failure instanceof Error errorFailure) throw errorFailure;
        throw new IllegalStateException("Failed to release descriptor resource lease", failure);
    }

    /**
     * Writes every declared descriptor from graph-resolved bindings.
     *
     * <p>Buffer ranges cover the complete logical buffer. For READ_WRITE
     * bindings the input and output SSA versions must resolve to the same
     * native allocation; otherwise a single Vulkan descriptor cannot
     * represent the declaration safely. The caller must keep the graph
     * execution scope alive until the dispatch submission has completed.</p>
     */
    public void writeResolvedBindings(
            SetHandle set, dev.chunkover.shandy.runtime.ShaderBindingResolver.ResolvedBindings resolved) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(resolved, "resolved");
        Objects.requireNonNull(set, "set");
        if (set.ownerPool() != this) {
            throw new IllegalArgumentException("Descriptor set belongs to a different pool");
        }
        set.ensureWritable();
        for (ShaderBindingLayout.Binding declaration : layout.bindings()) {
            switch (declaration.kind()) {
                case UNIFORM_BUFFER -> {
                    Object value = resolvedResource(resolved, declaration.name(),
                            dev.chunkover.shandy.runtime.ShaderBindingResolver.Direction.INPUT);
                    var bound = requireBoundBuffer(value, declaration.name());
                    writeBuffer(set, declaration.binding(),
                            bound.retainLease(), bound.descriptor().byteSize());
                }
                case STORAGE_BUFFER -> {
                    Object value = resolvedStorageResource(resolved, declaration);
                    var bound = requireBoundBuffer(value, declaration.name());
                    writeBuffer(set, declaration.binding(),
                            bound.retainLease(), bound.descriptor().byteSize());
                }
                case SAMPLED_TEXTURE -> {
                    Object value = resolvedResource(resolved, declaration.name(),
                            dev.chunkover.shandy.runtime.ShaderBindingResolver.Direction.INPUT);
                    var bound = requireBoundTexture(value, declaration.name());
                    writeSampledImage(set, declaration.binding(), bound.retainLease());
                }
                case STORAGE_TEXTURE -> {
                    Object value = resolvedStorageResource(resolved, declaration);
                    var bound = requireBoundTexture(value, declaration.name());
                    writeStorageImage(set, declaration.binding(), bound.retainLease());
                }
                case SAMPLER -> {
                    Object value = resolvedResource(resolved, declaration.name(),
                            dev.chunkover.shandy.runtime.ShaderBindingResolver.Direction.SAMPLER);
                    if (value instanceof ResourceLease<?> samplerLease) {
                        writeSampler(set, declaration.binding(), samplerLease);
                    } else if (value instanceof GpuSampler sampler) {
                        writeSampler(set, declaration.binding(), sampler);
                    } else {
                        throw new IllegalArgumentException("Resolved sampler binding has no native GpuSampler or ResourceLease: "
                                + declaration.name());
                    }
                }
            }
        }
    }

    private static Object resolvedStorageResource(
            dev.chunkover.shandy.runtime.ShaderBindingResolver.ResolvedBindings resolved,
            ShaderBindingLayout.Binding declaration) {
        if (declaration.access() == ShaderBindingLayout.Access.READ_WRITE) {
            Object input = resolvedResource(resolved, declaration.name(),
                    dev.chunkover.shandy.runtime.ShaderBindingResolver.Direction.INPUT);
            Object output = resolvedResource(resolved, declaration.name(),
                    dev.chunkover.shandy.runtime.ShaderBindingResolver.Direction.OUTPUT);
            Object inputNative = nativeResolvedResource(input);
            Object outputNative = nativeResolvedResource(output);
            if (inputNative != outputNative) {
                throw new IllegalArgumentException("READ_WRITE binding must resolve to one in-place native resource: "
                        + declaration.name());
            }
            return input;
        }
        return resolvedResource(resolved, declaration.name(),
                declaration.access() == ShaderBindingLayout.Access.READ_ONLY
                        ? dev.chunkover.shandy.runtime.ShaderBindingResolver.Direction.INPUT
                        : dev.chunkover.shandy.runtime.ShaderBindingResolver.Direction.OUTPUT);
    }

    private static Object resolvedResource(
            dev.chunkover.shandy.runtime.ShaderBindingResolver.ResolvedBindings resolved,
            String name, dev.chunkover.shandy.runtime.ShaderBindingResolver.Direction direction) {
        return resolved.require(name, direction).resource();
    }

    private static Object nativeResolvedResource(Object value) {
        if (value instanceof dev.chunkover.shandy.runtime.UnifiedRenderGraphExecutor.BoundBuffer bound) {
            return bound.nativeBuffer();
        }
        if (value instanceof dev.chunkover.shandy.runtime.UnifiedRenderGraphExecutor.BoundTexture bound) {
            return bound.view();
        }
        return value;
    }

    private static dev.chunkover.shandy.runtime.UnifiedRenderGraphExecutor.BoundBuffer requireBoundBuffer(
            Object value, String name) {
        if (!(value instanceof dev.chunkover.shandy.runtime.UnifiedRenderGraphExecutor.BoundBuffer bound)) {
            throw new IllegalArgumentException("Resolved binding is not a graph buffer: " + name);
        }
        return bound;
    }

    private static dev.chunkover.shandy.runtime.UnifiedRenderGraphExecutor.BoundTexture requireBoundTexture(
            Object value, String name) {
        if (!(value instanceof dev.chunkover.shandy.runtime.UnifiedRenderGraphExecutor.BoundTexture bound)) {
            throw new IllegalArgumentException("Resolved binding is not a graph texture: " + name);
        }
        return bound;
    }

    public int allocatedSetCount() {
        RenderSystem.assertOnRenderThread();
        ensureActive();
        int total = allocatedSets;
        for (NeoForgeVulkanDescriptorPool pool : overflowPools) total = Math.addExact(total, pool.allocatedSets);
        return total;
    }

    /** Number of native pools currently owned by this auto-growing allocator. */
    public int poolCount() {
        RenderSystem.assertOnRenderThread();
        ensureActive();
        return Math.addExact(1, overflowPools.size());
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
        if (this != rootPool) {
            throw new IllegalStateException("Overflow descriptor pools are owned by their root pool");
        }
        if (allocatedSetCount() != 0) {
            throw new IllegalStateException("Close all descriptor sets before closing their pool");
        }
        for (NeoForgeVulkanDescriptorPool pool : overflowPools) pool.destroyNativePool();
        overflowPools.clear();
        destroyNativePool();
    }

    private void destroyNativePool() {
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
        private final java.util.Map<Integer, AutoCloseable> resourceLeases = new java.util.LinkedHashMap<>();
        private final BitSet writtenBindings = new BitSet();

        private SetHandle(long set) {
            this.set = set;
        }

        private NeoForgeVulkanDescriptorPool ownerPool() {
            return rootPool;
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
            if (writtenBindings.cardinality() != layout.bindings().size()) {
                throw new IllegalStateException("Cannot dispatch an incomplete descriptor set; written "
                        + writtenBindings.cardinality() + " of " + layout.bindings().size() + " bindings");
            }
            dispatchReferences = Math.incrementExact(dispatchReferences);
        }

        private void markWritten(int binding) {
            RenderSystem.assertOnRenderThread();
            ensureWritable();
            writtenBindings.set(binding);
        }

        public boolean isComplete() {
            RenderSystem.assertOnRenderThread();
            handle();
            return writtenBindings.cardinality() == layout.bindings().size();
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
            Throwable failure = closeAllResourceLeases();
            if (failure instanceof RuntimeException runtimeFailure) throw runtimeFailure;
            if (failure instanceof Error errorFailure) throw errorFailure;
            if (failure instanceof Exception exceptionFailure) {
                throw new IllegalStateException("Failed to release descriptor resource lease", exceptionFailure);
            }
        }

        Throwable replaceResourceLease(int binding, AutoCloseable lease) {
            RenderSystem.assertOnRenderThread();
            ensureWritable();
            Objects.requireNonNull(lease, "lease");
            AutoCloseable previous = resourceLeases.put(binding, lease);
            // Rewriting a binding with the same transferred lease must not close
            // the lease that remains installed for that binding.
            if (previous == lease) return null;
            return closeResourceLease(previous);
        }

        Throwable clearResourceLease(int binding) {
            RenderSystem.assertOnRenderThread();
            ensureWritable();
            return closeResourceLease(resourceLeases.remove(binding));
        }

        private Throwable closeAllResourceLeases() {
            Throwable failure = null;
            var entries = new java.util.ArrayList<>(resourceLeases.entrySet());
            for (int i = entries.size() - 1; i >= 0; i--) {
                failure = appendCleanupFailure(failure, closeResourceLease(entries.get(i).getValue()));
            }
            resourceLeases.clear();
            return failure;
        }

        private Throwable closeResourceLease(AutoCloseable lease) {
            if (lease == null) return null;
            try {
                lease.close();
                return null;
            } catch (Exception | Error cleanupFailure) {
                return cleanupFailure;
            }
        }

        private Throwable appendCleanupFailure(Throwable failure, Throwable cleanupFailure) {
            if (cleanupFailure == null) return failure;
            if (failure == null) return cleanupFailure;
            if (failure != cleanupFailure) failure.addSuppressed(cleanupFailure);
            return failure;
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
