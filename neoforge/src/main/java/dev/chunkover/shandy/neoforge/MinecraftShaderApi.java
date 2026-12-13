package dev.chunkover.shandy.neoforge;

import com.mojang.blaze3d.pipeline.PipelineBuilder;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import net.minecraft.resources.Identifier;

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

    static String shader(ShaderSource source, Identifier id, ShaderType type) {
        return source.getShader(id, type);
    }

    static ShaderSource.CachedIncludeSource include(ShaderSource source, Identifier id) {
        return source.getInclude(id);
    }

    static CompiledRenderPipeline finish(CompiledRenderPipeline.Pending pending) {
        return pending.finishCompile();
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
