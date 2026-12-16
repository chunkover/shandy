package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ComputePipelineDescriptor;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Runs compute source ingestion and validates its declared local workgroup
 * dimensions against the pipeline descriptor before backend compilation.
 */
public final class ComputePipelinePreparer {
    private ComputePipelinePreparer() {}

    public static Result prepare(ComputePipelineDescriptor descriptor, ShaderSource resolver) {
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(resolver, "resolver");

        var preprocessed = ComputeShaderPreprocessor.preprocess(descriptor.shader(), resolver);
        if (!preprocessed.successful()) {
            return new Result(Optional.empty(), preprocessed.diagnostics(), Optional.empty());
        }

        var source = preprocessed.source().orElseThrow();
        var validation = ComputeShaderValidator.validate(source, descriptor);
        if (!validation.successful()) {
            return new Result(Optional.empty(), List.of(), validation.diagnostic());
        }
        return new Result(Optional.of(source), List.of(), Optional.empty());
    }

    public record Result(
            Optional<ShaderProgramPreprocessor.StageSource> source,
            List<ComputeShaderPreprocessor.Diagnostic> preprocessingDiagnostics,
            Optional<ComputeShaderValidator.Diagnostic> validationDiagnostic
    ) {
        public Result {
            Objects.requireNonNull(source, "source");
            preprocessingDiagnostics = List.copyOf(preprocessingDiagnostics);
            Objects.requireNonNull(validationDiagnostic, "validationDiagnostic");
            int failureKinds = (preprocessingDiagnostics.isEmpty() ? 0 : 1)
                    + (validationDiagnostic.isPresent() ? 1 : 0);
            if (source.isPresent() && failureKinds != 0 || source.isEmpty() && failureKinds != 1) {
                throw new IllegalArgumentException("Compute preparation must have either source or one failure kind");
            }
        }

        public boolean successful() { return source.isPresent(); }
    }
}
