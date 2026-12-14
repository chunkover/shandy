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
