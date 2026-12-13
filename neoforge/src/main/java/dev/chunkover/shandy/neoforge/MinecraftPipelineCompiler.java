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
import java.util.function.Supplier;

/**
 * Starts Minecraft 26.4 pipeline setup on the supplied render executor,
 * compiles asynchronously, and finalizes on that same executor.
 *
 * <p>PipelineBuilder construction and Pending.finishCompile() are both
 * confined to {@code renderExecutor}. The compilation executor is used only
 * for the asynchronous compile operation. The caller owns the returned
 * compiled pipeline and must close it on the render thread.</p>
 */
final class MinecraftPipelineCompiler {
    private MinecraftPipelineCompiler() {
    }

    static CompletableFuture<Optional<CompiledRenderPipeline>> compile(
            Supplier<GpuDevice> deviceSupplier,
            ShaderProgramPreprocessor.Program program,
            Identifier pipelineId,
            RenderPassLayout.Subpass subpass,
            Executor compilationExecutor,
            Executor renderExecutor
    ) {
        Objects.requireNonNull(deviceSupplier, "deviceSupplier");
        Objects.requireNonNull(program, "program");
        Objects.requireNonNull(pipelineId, "pipelineId");
        Objects.requireNonNull(subpass, "subpass");
        Objects.requireNonNull(compilationExecutor, "compilationExecutor");
        Objects.requireNonNull(renderExecutor, "renderExecutor");

        return PipelineCompilationCoordinator.startOn(renderExecutor, () -> {
            GpuDevice device = Objects.requireNonNull(deviceSupplier.get(), "deviceSupplier returned null");
            MinecraftShaderSource source = null;
            PipelineBuilder builder = null;
            try {
                source = new MinecraftShaderSource(program);
                builder = new PipelineBuilder(device);
                boolean parameterized = program.id().namespace().equals("shandy")
                        && program.id().path().equals("examples/post/vignette");
                RenderPipeline pipeline = MinecraftShaderApi.createPipeline(
                        pipelineId, source.vertexId(), source.fragmentId(), parameterized);
                MinecraftShaderSource compilationSource = source;
                PipelineBuilder compilationBuilder = builder;
                CompletableFuture<CompiledRenderPipeline.Pending> compilation =
                        MinecraftShaderApi.compileAsync(
                                compilationBuilder, pipeline, subpass, compilationSource, compilationExecutor);
                return PipelineCompilationCoordinator.finalizeOn(
                        compilation,
                        () -> closeSetupResources(compilationSource, compilationBuilder),
                        renderExecutor,
                        CompiledRenderPipeline.Pending::finishCompile
                );
            } catch (RuntimeException | Error failure) {
                closeAfterSetupFailure(source, builder, failure);
                throw failure;
            }
        });
    }

    private static void closeSetupResources(MinecraftShaderSource source, PipelineBuilder builder) {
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
    }

    private static void closeAfterSetupFailure(
            MinecraftShaderSource source,
            PipelineBuilder builder,
            Throwable failure
    ) {
        if (source != null) {
            try {
                source.close();
            } catch (RuntimeException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
        }
        if (builder != null) {
            try {
                builder.close();
            } catch (RuntimeException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
        }
    }
}
