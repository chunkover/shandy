package dev.chunkover.shandy.neoforge;

import com.mojang.blaze3d.pipeline.PipelineBuilder;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import dev.chunkover.shandy.api.ShaderBindingLayout;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import net.minecraft.resources.Identifier;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import org.jspecify.annotations.Nullable;

/**
 * Compile-time compatibility checks for the Minecraft 26.4 shader frontend.
 *
 * <p>This class deliberately does not create GPU resources or compile a
 * pipeline. Its method signatures make the exact resolved NeoForge/Minecraft
 * artifact prove that the shader-source and pipeline-builder contracts used
 * by the adapter are available.</p>
 */
final class MinecraftShaderApi {
    private MinecraftShaderApi() {
    }

    static RenderPipeline createPipeline(
            Identifier location, Identifier vertexShader, Identifier fragmentShader, boolean parameterized
    ) {
        RenderPipeline.Builder builder = RenderPipeline.builder()
                .withLocation(location)
                .withVertexShader(vertexShader)
                .withFragmentShader(fragmentShader)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(ColorTargetState.DEFAULT);
        BindGroupLayout.Builder bindGroup = BindGroupLayout.builder()
                .withUniform("InSampler", UniformType.COMBINED_IMAGE_SAMPLER);
        if (parameterized) {
            bindGroup.withUniform("EffectParameters", UniformType.UNIFORM_BUFFER);
        }
        builder.withBindGroupLayout(bindGroup.build());
        return builder.build();
    }

    static RenderPipeline.Builder withShaderBindings(
            RenderPipeline.Builder builder, ShaderBindingLayout layout) {
        Objects.requireNonNull(builder, "builder");
        Objects.requireNonNull(layout, "layout");
        MinecraftShaderBindings.validateSupported(layout);
        int maximumGroup = layout.bindings().stream()
                .mapToInt(ShaderBindingLayout.Binding::group).max().orElse(-1);
        for (int group = 0; group <= maximumGroup; group++) {
            final int groupIndex = group;
            List<ShaderBindingLayout.Binding> groupBindings = layout.bindings().stream()
                    .filter(binding -> binding.group() == groupIndex)
                    .sorted(Comparator.comparingInt(ShaderBindingLayout.Binding::binding))
                    .toList();
            if (groupBindings.isEmpty()) {
                throw new IllegalArgumentException("Shader binding groups must be contiguous from zero");
            }
            BindGroupLayout.Builder nativeGroup = BindGroupLayout.builder();
            for (int index = 0; index < groupBindings.size(); index++) {
                ShaderBindingLayout.Binding binding = groupBindings.get(index);
                if (binding.binding() != index) {
                    throw new IllegalArgumentException("RenderPearl requires contiguous binding indices in group "
                            + groupIndex + "; expected " + index + " but found " + binding.binding());
                }
                UniformType type = switch (binding.kind()) {
                    case UNIFORM_BUFFER -> UniformType.UNIFORM_BUFFER;
                    case SAMPLED_TEXTURE -> UniformType.COMBINED_IMAGE_SAMPLER;
                    case STORAGE_BUFFER -> UniformType.STORAGE_BUFFER;
                    case STORAGE_TEXTURE, SAMPLER -> throw new UnsupportedOperationException(
                            "Unsupported RenderPearl binding kind: " + binding.kind());
                };
                nativeGroup.withUniform(binding.name(), type);
            }
            builder.withBindGroupLayout(nativeGroup.build());
        }
        return builder;
    }

    static String shader(ShaderSource source, Identifier id, ShaderType type) {
        return source.getShader(id, type);
    }

    static ShaderSource.CachedIncludeSource include(ShaderSource source, Identifier id) {
        return source.getInclude(id);
    }

    static @Nullable CompiledRenderPipeline finish(CompiledRenderPipeline.Pending pending) {
        return pending.finishCompile();
    }

    static CompletableFuture<CompiledRenderPipeline.Pending> compileAsync(
            PipelineBuilder builder,
            RenderPipeline pipeline,
            RenderPassLayout.Subpass subpass,
            ShaderSource source,
            Executor executor
    ) {
        return builder.compilePipeline(pipeline, subpass, source, executor);
    }

    static CompiledRenderPipeline.Pending compile(
            PipelineBuilder builder,
            RenderPipeline pipeline,
            RenderPassLayout.Subpass subpass,
            ShaderSource source
    ) {
        return builder.compilePipeline(pipeline, subpass, source);
    }
}
