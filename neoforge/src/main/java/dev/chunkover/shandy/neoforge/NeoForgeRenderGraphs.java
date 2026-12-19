package dev.chunkover.shandy.neoforge;

import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.chunkover.shandy.api.UnifiedRenderGraph;
import dev.chunkover.shandy.api.ComputeLimits;
import dev.chunkover.shandy.api.ShaderBindingLayout;
import dev.chunkover.shandy.runtime.ShaderBindingResolver;
import dev.chunkover.shandy.runtime.BufferResourceAllocator;
import dev.chunkover.shandy.runtime.TransientResourceAllocator;
import dev.chunkover.shandy.runtime.UnifiedRenderGraphExecutor;
import dev.chunkover.shandy.runtime.UnifiedRenderGraphRuntime;
import dev.chunkover.shandy.runtime.VulkanQueueTopology;

import java.util.Optional;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;

import java.util.Objects;

/**
 * Public loader entry point for preparing, allocating, and executing mixed
 * texture/buffer render graphs on Minecraft's render thread.
 */
public final class NeoForgeRenderGraphs {
    private NeoForgeRenderGraphs() {}

    /**
     * Returns the active Vulkan queue arrangement when Minecraft is using
     * RenderPearl's Vulkan backend. An empty result means Vulkan is not active.
     *
     * <p>This is diagnostic information only. It does not expose queue handles,
     * authorize submissions, or imply compute capability.</p>
     */
    public static Optional<VulkanQueueTopology> activeVulkanQueueTopology() {
        RenderSystem.assertOnRenderThread();
        return NeoForgeVulkanDeviceAccess.activeQueueTopology();
    }

    /** Returns the active Vulkan device's queried compute limits, or empty when Vulkan is inactive. */
    public static Optional<ComputeLimits> activeVulkanComputeLimits() {
        RenderSystem.assertOnRenderThread();
        return NeoForgeVulkanDeviceAccess.activeComputeLimits();
    }

    /** Compiles both typed resource graphs and merges their pass schedule. */
    public static UnifiedRenderGraphRuntime.PreparedGraph prepare(UnifiedRenderGraph graph) {
        return UnifiedRenderGraphRuntime.prepare(Objects.requireNonNull(graph, "graph"));
    }

    /**
     * Allocates transient textures and buffers using the active loader backend.
     * Must be called on Minecraft's render thread after client GPU initialization.
     */
    public static UnifiedRenderGraphRuntime.AllocatedGraph allocate(
            UnifiedRenderGraphRuntime.PreparedGraph prepared) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(prepared, "prepared");
        var backend = NeoForgeRenderTargetEvents.requireGpuBackend();
        return prepared.allocate(backend,
                new TransientResourceAllocator.ResourceFactory<>() {
                    @Override public Object create(dev.chunkover.shandy.api.RenderResourceDescriptor descriptor) {
                        return MinecraftTransientTexture.create(RenderSystem.getDevice(), descriptor);
                    }
                    @Override public void destroy(Object resource) {
                        ((MinecraftTransientTexture) resource).close();
                    }
                },
                new BufferResourceAllocator.ResourceFactory<>() {
                    @Override public Object create(dev.chunkover.shandy.api.BufferResourceDescriptor descriptor) {
                        return MinecraftGpuBuffer.create(RenderSystem.getDevice(), descriptor);
                    }
                    @Override public void destroy(Object resource) {
                        ((MinecraftGpuBuffer) resource).close();
                    }
                });
    }

    /**
     * Records the merged graph in one RenderPearl encoder and submits once.
     * The pass recorder must translate each declaration to compatible native
     * commands; all graph resource leases remain alive through submission.
     */
    public static UnifiedRenderGraphExecutor.ExecutionResult execute(
            UnifiedRenderGraphRuntime.AllocatedGraph graph,
            UnifiedRenderGraphExecutor.TextureResolver textureResolver,
            UnifiedRenderGraphExecutor.BufferResolver bufferResolver,
            PassRecorder recorder) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(recorder, "recorder");
        return MinecraftUnifiedRenderGraphExecutor.execute(RenderSystem.getDevice(), graph,
                textureResolver, bufferResolver, recorder::record);
    }

    /**
     * Adds the RenderPearl-supported subset of a common shader binding layout
     * to a Minecraft pipeline builder. Unsupported binding kinds fail early.
     */
    public static RenderPipeline.Builder configurePipelineBindings(
            RenderPipeline.Builder builder, ShaderBindingLayout layout) {
        RenderSystem.assertOnRenderThread();
        return MinecraftShaderApi.withShaderBindings(builder, layout);
    }

    /**
     * Records a compute dispatch into the active RenderPearl device submission.
     * Submit the supplied frontend encoder only after all recording is complete.
     */
    public static void recordVulkanComputeDispatch(
            GpuDevice device,
            CommandEncoder commandEncoder,
            NeoForgeVulkanComputePipeline pipeline,
            List<NeoForgeVulkanDescriptorPool.SetHandle> descriptorSets,
            int groupsX, int groupsY, int groupsZ) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(device, "device");
        Objects.requireNonNull(commandEncoder, "commandEncoder");
        Objects.requireNonNull(pipeline, "pipeline");
        if (device.createCommandEncoder() != commandEncoder) {
            throw new IllegalArgumentException("Command encoder does not belong to the supplied active device");
        }
        var backendEncoder = NeoForgeVulkanDeviceAccess.activeSharedGraphicsComputeEncoder()
                .orElseThrow(() -> new UnsupportedOperationException(
                        "Compute dispatch requires Vulkan with a shared graphics/compute queue family"));
        pipeline.recordDispatch(backendEncoder, descriptorSets, groupsX, groupsY, groupsZ);
    }

    /**
     * Resolves one unified graph compute pass, writes all declared descriptor
     * groups, and records its dispatch into the active Vulkan submission.
     * Graph execution leases must be retired by the enclosing graph executor
     * after the submission completes.
     */
    public static ShaderBindingResolver.ResolvedBindings recordVulkanComputePass(
            GpuDevice device,
            CommandEncoder commandEncoder,
            NeoForgeVulkanComputePipeline pipeline,
            ShaderBindingLayout bindingLayout,
            UnifiedRenderGraphExecutor.PassContext context,
            Map<String, ?> samplers,
            List<NeoForgeVulkanDescriptorPool> descriptorPools,
            List<NeoForgeVulkanDescriptorPool.SetHandle> descriptorSets,
            int groupsX, int groupsY, int groupsZ) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(bindingLayout, "bindingLayout");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(samplers, "samplers");
        Objects.requireNonNull(descriptorPools, "descriptorPools");
        Objects.requireNonNull(descriptorSets, "descriptorSets");
        if (descriptorPools.size() != descriptorSets.size()) {
            throw new IllegalArgumentException("Descriptor pool and set counts must match");
        }
        ShaderBindingResolver.ResolvedBindings resolved =
                ShaderBindingResolver.resolve(bindingLayout, context, samplers);
        for (int index = 0; index < descriptorPools.size(); index++) {
            Objects.requireNonNull(descriptorPools.get(index), "descriptor pool")
                    .writeResolvedBindings(
                            Objects.requireNonNull(descriptorSets.get(index), "descriptor set"), resolved);
        }
        recordVulkanComputeDispatch(device, commandEncoder, pipeline,
                descriptorSets, groupsX, groupsY, groupsZ);
        return resolved;
    }

    /**
     * Allocates one descriptor set per pipeline group, writes the current graph
     * pass bindings, records dispatch, then requests set retirement. The native
     * dispatch reference defers actual set freeing until GPU completion.
     */
    public static ShaderBindingResolver.ResolvedBindings recordVulkanComputePass(
            GpuDevice device,
            CommandEncoder commandEncoder,
            NeoForgeVulkanComputePipeline pipeline,
            ShaderBindingLayout bindingLayout,
            UnifiedRenderGraphExecutor.PassContext context,
            Map<String, ?> samplers,
            List<NeoForgeVulkanDescriptorPool> descriptorPools,
            int groupsX, int groupsY, int groupsZ) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(descriptorPools, "descriptorPools");
        List<NeoForgeVulkanDescriptorPool.SetHandle> sets = new java.util.ArrayList<>(descriptorPools.size());
        Throwable failure = null;
        try {
            for (NeoForgeVulkanDescriptorPool pool : descriptorPools) {
                sets.add(Objects.requireNonNull(pool, "descriptor pool").allocateSet());
            }
            ShaderBindingResolver.ResolvedBindings resolved =
                    ShaderBindingResolver.resolve(bindingLayout, context, samplers);
            for (int index = 0; index < descriptorPools.size(); index++) {
                descriptorPools.get(index).writeResolvedBindings(sets.get(index), resolved);
            }
            recordVulkanComputeDispatch(device, commandEncoder, pipeline, sets,
                    groupsX, groupsY, groupsZ);
            return resolved;
        } catch (RuntimeException | Error thrown) {
            failure = thrown;
            throw thrown;
        } finally {
            for (int index = sets.size() - 1; index >= 0; index--) {
                try {
                    sets.get(index).close();
                } catch (RuntimeException | Error cleanup) {
                    if (failure != null) {
                        if (cleanup != failure) failure.addSuppressed(cleanup);
                    } else {
                        throw cleanup;
                    }
                }
            }
        }
    }

    /** Creates a native Vulkan descriptor-set layout for one shader binding group. */
    public static NeoForgeVulkanDescriptorSetLayout createVulkanDescriptorSetLayout(
            ShaderBindingLayout layout, int group) {
        return NeoForgeVulkanDescriptorSetLayout.create(layout, group);
    }

    /** Creates a Vulkan descriptor pool for repeated allocations from one layout. */
    public static NeoForgeVulkanDescriptorPool createVulkanDescriptorPool(
            NeoForgeVulkanDescriptorSetLayout layout, int maxSets) {
        RenderSystem.assertOnRenderThread();
        return NeoForgeVulkanDescriptorPool.create(layout, maxSets);
    }

    /** Creates a native Vulkan compute pipeline from SPIR-V supplied by the caller. */
    public static NeoForgeVulkanComputePipeline createVulkanComputePipeline(
            ByteBuffer spirv, List<NeoForgeVulkanDescriptorSetLayout> descriptorLayouts) {
        RenderSystem.assertOnRenderThread();
        return NeoForgeVulkanComputePipeline.create(spirv, descriptorLayouts);
    }

    /** Creates a compute pipeline after validating SPIR-V descriptor declarations against Shandy's layout. */
    public static NeoForgeVulkanComputePipeline createVulkanComputePipeline(
            ByteBuffer spirv,
            dev.chunkover.shandy.api.ShaderBindingLayout bindingLayout,
            List<NeoForgeVulkanDescriptorSetLayout> descriptorLayouts) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(descriptorLayouts, "descriptorLayouts");
        java.util.List<dev.chunkover.shandy.api.ShaderBindingLayout.Binding> nativeBindings = new java.util.ArrayList<>();
        for (int group = 0; group < descriptorLayouts.size(); group++) {
            NeoForgeVulkanDescriptorSetLayout nativeLayout = Objects.requireNonNull(descriptorLayouts.get(group), "descriptor layout");
            if (nativeLayout.group() != group) {
                throw new IllegalArgumentException("Descriptor set layouts must cover groups 0..N-1 in order");
            }
            nativeBindings.addAll(nativeLayout.bindings());
        }
        java.util.List<dev.chunkover.shandy.api.ShaderBindingLayout.Binding> expectedBindings = bindingLayout.bindings();
        nativeBindings.sort(java.util.Comparator.comparingInt(dev.chunkover.shandy.api.ShaderBindingLayout.Binding::group)
                .thenComparingInt(dev.chunkover.shandy.api.ShaderBindingLayout.Binding::binding));
        if (!nativeBindings.equals(expectedBindings)) {
            throw new IllegalArgumentException("Native Vulkan descriptor-set layouts do not exactly match the logical shader binding layout");
        }
        dev.chunkover.shandy.runtime.SpirvDescriptorBindings.validate(spirv, bindingLayout);
        return NeoForgeVulkanComputePipeline.create(spirv, descriptorLayouts);
    }

    /** Writes one uniform or storage buffer descriptor into a native Vulkan set. */
    public static void writeVulkanBufferDescriptor(
            NeoForgeVulkanDescriptorPool pool,
            NeoForgeVulkanDescriptorPool.SetHandle set,
            int binding,
            GpuBuffer buffer,
            long range) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(pool, "pool").writeBuffer(set, binding, buffer, range);
    }

    /** Writes a Vulkan sampled-image descriptor. */
    public static void writeVulkanSampledImageDescriptor(
            NeoForgeVulkanDescriptorPool pool,
            NeoForgeVulkanDescriptorPool.SetHandle set,
            int binding,
            com.mojang.renderpearl.api.textures.GpuTextureView view) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(pool, "pool").writeSampledImage(set, binding, view);
    }

    /** Writes a Vulkan sampler descriptor. */
    public static void writeVulkanStorageImageDescriptor(
            NeoForgeVulkanDescriptorPool pool, NeoForgeVulkanDescriptorPool.SetHandle set, int binding,
            com.mojang.renderpearl.api.textures.GpuTextureView view) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(pool, "pool").writeStorageImage(
                Objects.requireNonNull(set, "set"), binding,
                Objects.requireNonNull(view, "view"));
    }

    public static void writeVulkanSamplerDescriptor(
            NeoForgeVulkanDescriptorPool pool,
            NeoForgeVulkanDescriptorPool.SetHandle set,
            int binding,
            GpuSampler sampler) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(pool, "pool").writeSampler(set, binding, sampler);
    }


    /**
     * Populates a Vulkan descriptor set from graph-resolved shader bindings.
     * The graph execution scope must remain alive through GPU completion.
     */
    public static void writeVulkanResolvedDescriptors(
            NeoForgeVulkanDescriptorPool pool, NeoForgeVulkanDescriptorPool.SetHandle set,
            ShaderBindingResolver.ResolvedBindings resolved) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(pool, "pool").writeResolvedBindings(set, resolved);
    }

    /**
     * Applies resolved graph resources to an active RenderPearl render pass.
     * Sampled textures use the supplied combined-image sampler.
     */
    public static void bindShaderResources(
            RenderPass pass, ShaderBindingResolver.ResolvedBindings bindings) {
        RenderSystem.assertOnRenderThread();
        MinecraftShaderBindings.bind(pass, bindings);
    }

    public static void bindShaderResources(
            RenderPass pass, ShaderBindingResolver.ResolvedBindings bindings, GpuSampler sampler) {
        RenderSystem.assertOnRenderThread();
        MinecraftShaderBindings.bind(pass, bindings, sampler);
    }

    @FunctionalInterface
    public interface PassRecorder {
        void record(GpuDevice device, CommandEncoder encoder,
                    UnifiedRenderGraphExecutor.PassContext context);
    }
}
