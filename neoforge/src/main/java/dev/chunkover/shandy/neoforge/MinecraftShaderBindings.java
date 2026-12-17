package dev.chunkover.shandy.neoforge;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.chunkover.shandy.api.ShaderBindingLayout;
import dev.chunkover.shandy.runtime.ShaderBindingResolver;
import dev.chunkover.shandy.runtime.UnifiedRenderGraphExecutor;

import java.util.Objects;

/** Applies the RenderPearl binding subset supported by Minecraft 26.4. */
public final class MinecraftShaderBindings {
    private MinecraftShaderBindings() {}

    /**
     * Binds sampled textures and uniform buffers by shader uniform name.
     * RenderPearl exposes combined image samplers, so one caller-supplied
     * sampler is paired with each sampled texture binding.
     */
    public static void bind(RenderPass pass, ShaderBindingResolver.ResolvedBindings bindings) {
        bind(pass, bindings, null);
    }

    public static void bind(RenderPass pass, ShaderBindingResolver.ResolvedBindings bindings,
                            GpuSampler sampler) {
        Objects.requireNonNull(pass, "pass");
        Objects.requireNonNull(bindings, "bindings");
        for (var binding : bindings.bindings()) {
            switch (binding.declaration().kind()) {
                case SAMPLED_TEXTURE -> {
                    if (binding.direction() != ShaderBindingResolver.Direction.INPUT
                            || !(binding.resource() instanceof UnifiedRenderGraphExecutor.BoundTexture texture)) {
                        throw new IllegalArgumentException("Sampled texture binding must resolve to a graph input");
                    }
                    Object view = texture.view();
                    if (!(view instanceof GpuTextureView nativeView)) {
                        throw new IllegalArgumentException("Texture binding is not a RenderPearl GpuTextureView: "
                                + binding.declaration().name());
                    }
                    if (sampler == null) {
                        throw new IllegalArgumentException("Sampled texture binding requires a sampler: "
                                + binding.declaration().name());
                    }
                    pass.setUniform(binding.declaration().name(), nativeView, sampler);
                }
                case UNIFORM_BUFFER -> {
                    if (binding.direction() != ShaderBindingResolver.Direction.INPUT
                            || !(binding.resource() instanceof UnifiedRenderGraphExecutor.BoundBuffer buffer)) {
                        throw new IllegalArgumentException("Uniform buffer binding must resolve to a graph input");
                    }
                    Object nativeHandle = buffer.nativeBuffer();
                    if (!(nativeHandle instanceof GpuBuffer nativeBuffer)) {
                        throw new IllegalArgumentException("Buffer binding is not a RenderPearl GpuBuffer: "
                                + binding.declaration().name());
                    }
                    pass.setUniform(binding.declaration().name(),
                            nativeBuffer.slice(0, buffer.descriptor().byteSize()));
                }
                case STORAGE_BUFFER, STORAGE_TEXTURE, SAMPLER -> throw new UnsupportedOperationException(
                        "Minecraft 26.4 RenderPearl does not expose this binding kind through its public pass API: "
                                + binding.declaration().kind());
over.shandy.neoforge;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.chunkover.shandy.api.ShaderBindingLayout;
import dev.chunkover.shandy.runtime.ShaderBindingResolver;
import dev.chunkover.shandy.runtime.UnifiedRenderGraphExecutor;

import java.util.Objects;

/** Applies the RenderPearl binding subset supported by Minecraft 26.4. */
public final class MinecraftShaderBindings {
    private MinecraftShaderBindings() {}

    /**
     * Binds sampled textures and uniform buffers by shader uniform name.
     * RenderPearl exposes combined image samplers, so one caller-supplied
     * sampler is paired with each sampled texture binding.
     */
    public static void bind(RenderPass pass, ShaderBindingResolver.ResolvedBindings bindings) {
        bind(pass, bindings, null);
    }

    public static void bind(RenderPass pass, ShaderBindingResolver.ResolvedBindings bindings,
                            GpuSampler sampler) {
        Objects.requireNonNull(pass, "pass");
        Objects.requireNonNull(bindings, "bindings");
        for (var binding : bindings.bindings()) {
            switch (binding.declaration().kind()) {
                case SAMPLED_TEXTURE -> {
                    if (binding.direction() != ShaderBindingResolver.Direction.INPUT
                            || !(binding.resource() instanceof UnifiedRenderGraphExecutor.BoundTexture texture)) {
                        throw new IllegalArgumentException("Sampled texture binding must resolve to a graph input");
                    }
                    Object view = texture.view();
                    if (!(view instanceof GpuTextureView nativeView)) {
                        throw new IllegalArgumentException("Texture binding is not a RenderPearl GpuTextureView: "
                                + binding.declaration().name());
                    }
                    if (sampler == null) {
                        throw new IllegalArgumentException("Sampled texture binding requires a sampler: "
                                + binding.declaration().name());
                    }
                    pass.setUniform(binding.declaration().name(), nativeView, sampler);
                }
                case UNIFORM_BUFFER -> {
                    if (binding.direction() != ShaderBindingResolver.Direction.INPUT
                            || !(binding.resource() instanceof UnifiedRenderGraphExecutor.BoundBuffer buffer)) {
                        throw new IllegalArgumentException("Uniform buffer binding must resolve to a graph input");
                    }
                    Object nativeHandle = buffer.nativeBuffer();
                    if (!(nativeHandle instanceof GpuBuffer nativeBuffer)) {
                        throw new IllegalArgumentException("Buffer binding is not a RenderPearl GpuBuffer: "
                                + binding.declaration().name());
                    }
                    pass.setUniform(binding.declaration().name(),
                            nativeBuffer.slice(0, buffer.descriptor().byteSize()));
                }
                case STORAGE_BUFFER -> {
                    String name = binding.declaration().name();
                    if (!boundStorageNames.add(name)) continue;
                    requireVulkanStorageSupport();
                    GpuBuffer nativeBuffer = null;
                    long boundSize = -1;
                    for (var candidate : bindings.bindings()) {
                        if (candidate.declaration().kind() != ShaderBindingLayout.Kind.STORAGE_BUFFER
                                || !candidate.declaration().name().equals(name)) {
                            continue;
                        }
                        if (candidate.direction() != ShaderBindingResolver.Direction.INPUT
                                && candidate.direction() != ShaderBindingResolver.Direction.OUTPUT) {
                            throw new IllegalArgumentException(
                                    "Storage buffer binding must resolve to graph input/output: " + name);
                        }
                        if (!(candidate.resource() instanceof UnifiedRenderGraphExecutor.BoundBuffer bound)) {
                            throw new IllegalArgumentException(
                                    "Storage buffer binding is not a graph buffer: " + name);
                        }
                        if (!bound.descriptor().usages().contains(
                                dev.chunkover.shandy.api.BufferResourceDescriptor.Usage.STORAGE)) {
                            throw new IllegalArgumentException(
                                    "Graph buffer lacks STORAGE usage: " + name);
                        }
                        Object handle = bound.nativeBuffer();
                        if (!(handle instanceof GpuBuffer candidateBuffer)) {
                            throw new IllegalArgumentException(
                                    "Storage binding is not a RenderPearl GpuBuffer: " + name);
                        }
                        if ((candidateBuffer.usage() & VulkanStorageBufferUsage.MARKER) == 0) {
                            throw new UnsupportedOperationException(
                                    "Storage buffer was not created by the Vulkan storage allocator: " + name);
                        }
                        if (nativeBuffer != null && nativeBuffer != candidateBuffer) {
                            throw new UnsupportedOperationException(
                                    "Read/write storage binding requires input and output SSA versions "
                                            + "to resolve to the same native buffer: " + name);
                        }
                        if (boundSize >= 0 && boundSize != bound.descriptor().byteSize()) {
                            throw new IllegalArgumentException(
                                    "Storage buffer SSA versions disagree on binding size: " + name);
                        }
                        nativeBuffer = candidateBuffer;
                        boundSize = bound.descriptor().byteSize();
                    }
                    if (nativeBuffer == null || boundSize <= 0) {
                        throw new IllegalArgumentException("Storage buffer binding has no resolved graph resource: " + name);
                    }
                    pass.setUniform(name, nativeBuffer.slice(0, boundSize));
                }
                case STORAGE_TEXTURE, SAMPLER -> throw new UnsupportedOperationException(
                        "Minecraft 26.4 RenderPearl does not expose this binding kind through its public pass API: "
                                + binding.declaration().kind());
            }
        }
    }

    /** Fails early when a declaration cannot be represented by RenderPearl's current layout API. */
    public static void validateSupported(ShaderBindingLayout layout) {
        Objects.requireNonNull(layout, "layout");
        for (var binding : layout.bindings()) {
            if (!binding.visibility().stream().allMatch(stage ->
                    stage == dev.chunkover.shandy.api.ShaderStage.VERTEX
                            || stage == dev.chunkover.shandy.api.ShaderStage.FRAGMENT)) {
                throw new UnsupportedOperationException("Render pipelines cannot expose COMPUTE visibility");
            }
            switch (binding.kind()) {
                case UNIFORM_BUFFER, SAMPLED_TEXTURE -> { }
                case STORAGE_BUFFER, STORAGE_TEXTURE, SAMPLER -> throw new UnsupportedOperationException(
                        "Unsupported RenderPearl binding kind: " + binding.kind());
            }
        }
    }
}
