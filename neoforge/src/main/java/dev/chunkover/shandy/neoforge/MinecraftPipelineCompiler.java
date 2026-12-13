package dev.chunkover.shandy.neoforge;

import com.mojang.blaze3d.pipeline.PipelineBuilder;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import dev.chunkover.shandy.runtime.PipelineCompilationCoordinator;
import dev.chunkover.shandy.runtime.ShaderProgramPreprocessor;
import net.minecraft.resources.Identifier;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Starts one Minecraft 26.4 pipeline compilation and finalizes it on the
 * caller-supplied render/reload executor.
 *
 * <p>The caller owns the returned compiled pipeline and must close it on the
 * render thread. Both executors must remain operational until the returned
 * future completes.</p>
 */
final class MinecraftPipelineCompiler {
    private MinecraftPipelineCompiler() {
    }

    static CompletableFuture<Optional<CompiledRenderPipeline>> compile(
            GpuDevice device,
            ShaderProgramPreprocessor.Program program,
            Identifier pipelineId,
            RenderPassLayout.Subpass subpass,
            Executor compilationExecutor,
            Executor finalizationExecutor
    ) {
        Objects.requireNonNull(device, "device");
        Objects.requireNonNull(program, "program");
        Objects.requireNonNull(pipelineId, "pipelineId");
        Objects.requireNonNull(subpass, "subpass");
        Objects.requireNonNull(compilationExecutor, "compilationExecutor");
        Objects.requireNonNull(finalizationExecutor, "finalizationExecutor");

        MinecraftShaderSource source = new MinecraftShaderSource(program);
        PipelineBuilder builder = new PipelineBuilder(device);
        try {
            RenderPipeline pipeline = MinecraftShaderApi.createPipeline(
                    pipelineId, source.vertexId(), source.fragmentId());
            CompletableFuture<CompiledRenderPipeline.Pending> compilation =
                    MinecraftShaderApi.compileAsync(
                            builder, pipeline, subpass, source, compilationExecutor);
            return PipelineCompilationCoordinator.finalizeOn(
                    compilation,
                    () -> {
                        RuntimeException failure = null;
                        try {
                            source.close();
                        } catch (RuntimeException closeFailure) {
                            failure = closeFailure;
                        }
                        try {
                            builder.close();
                        } catch (RuntimeException closeFailure) {
                            if (failure == null) {
                                failure = closeFailure;
                            } else {
                                failure.addSuppressed(closeFailure);
                            }
                        }
                        if (failure != null) {
                            throw failure;
                        }
                    },
                    finalizationExecutor,
                    CompiledRenderPipeline.Pending::finishCompile
            );
        } catch (RuntimeException | Error failure) {
            try {
                source.close();
            } catch (RuntimeException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            try {
                builder.close();
            } catch (RuntimeException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }
}
