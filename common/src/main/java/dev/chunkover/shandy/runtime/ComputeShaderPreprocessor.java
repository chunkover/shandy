package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Prepares one compute shader source and expands Shandy GLSL includes.
 *
 * <p>This is source preparation only. It does not create a native compute
 * pipeline, bind resources, dispatch workgroups, or imply that a backend
 * supports compute execution.</p>
 */
public final class ComputeShaderPreprocessor {
    private ComputeShaderPreprocessor() {
    }

    public static Result preprocess(ShaderResourceId shaderId, ShaderSource resolver) {
        Objects.requireNonNull(shaderId, "shaderId");
        Objects.requireNonNull(resolver, "resolver");

        Optional<String> original = resolver.find(shaderId, ShaderStage.COMPUTE);
        if (original.isEmpty()) {
            return new Result(Optional.empty(), List.of(new Diagnostic(
                    ShaderProgramPreprocessor.Code.MISSING_STAGE, shaderId, Optional.empty())));
        }

        GlslIncludePreprocessor.Result included =
                GlslIncludePreprocessor.preprocess(shaderId, original.orElseThrow(), resolver);
        if (!included.successful()) {
            List<Diagnostic> diagnostics = included.diagnostics().stream()
                    .map(diagnostic -> new Diagnostic(
                            ShaderProgramPreprocessor.Code.INCLUDE_PREPROCESSING_FAILED,
                            shaderId,
                            Optional.of(diagnostic)))
                    .toList();
            return new Result(Optional.empty(), diagnostics);
        }

        return new Result(Optional.of(new ShaderProgramPreprocessor.StageSource(
                ShaderStage.COMPUTE,
                included.source().orElseThrow(),
                included.sourceMap())), List.of());
    }

    public record Diagnostic(
            ShaderProgramPreprocessor.Code code,
            ShaderResourceId shaderId,
            Optional<GlslIncludePreprocessor.Diagnostic> includeDiagnostic
    ) {
        public Diagnostic {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(shaderId, "shaderId");
            Objects.requireNonNull(includeDiagnostic, "includeDiagnostic");
            if ((code == ShaderProgramPreprocessor.Code.MISSING_STAGE) == includeDiagnostic.isPresent()) {
                throw new IllegalArgumentException("Diagnostic payload does not match its code");
            }
        }
    }

    public record Result(
            Optional<ShaderProgramPreprocessor.StageSource> source,
            List<Diagnostic> diagnostics
    ) {
        public Result {
            Objects.requireNonNull(source, "source");
            diagnostics = List.copyOf(diagnostics);
            if (source.isPresent() && !diagnostics.isEmpty()) {
                throw new IllegalArgumentException("Successful preprocessing cannot contain diagnostics");
            }
            if (source.isEmpty() && diagnostics.isEmpty()) {
                throw new IllegalArgumentException("Failed preprocessing must contain diagnostics");
            }
            source.ifPresent(value -> {
                if (value.stage() != ShaderStage.COMPUTE) {
                    throw new IllegalArgumentException("Compute preprocessing must return a compute stage");
                }
            });
        }

        public boolean successful() {
            return source.isPresent();
        }
    }
}
