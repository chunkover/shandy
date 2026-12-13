package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Prepares both stages of one Shandy shader program from a single source
 * resolver, expanding Shandy includes before a platform compiler is invoked.
 *
 * <p>The caller is responsible for keeping the resolver's generation alive
 * for the entire preparation operation. When the resolver is backed by
 * generation-owned native resources, acquire and retain a repository lease
 * around the complete compile operation, not merely this synchronous call.</p>
 */
public final class ShaderProgramPreprocessor {
    private ShaderProgramPreprocessor() {
    }

    /**
     * Preprocesses the vertex and fragment stages sharing {@code programId}.
     * Both stages resolve includes through the exact same resolver instance.
     */
    public static Result preprocess(ShaderResourceId programId, ShaderSource resolver) {
        Objects.requireNonNull(programId, "programId");
        Objects.requireNonNull(resolver, "resolver");

        List<Diagnostic> diagnostics = new ArrayList<>();
        Optional<StageSource> vertex = preprocessStage(
                programId, ShaderStage.VERTEX, resolver, diagnostics);
        Optional<StageSource> fragment = preprocessStage(
                programId, ShaderStage.FRAGMENT, resolver, diagnostics);

        if (!diagnostics.isEmpty()) {
            return new Result(Optional.empty(), diagnostics);
        }

        return new Result(Optional.of(new Program(
                programId,
                vertex.orElseThrow(),
                fragment.orElseThrow()
        )), List.of());
    }

    private static Optional<StageSource> preprocessStage(
            ShaderResourceId programId,
            ShaderStage stage,
            ShaderSource resolver,
            List<Diagnostic> diagnostics
    ) {
        Optional<String> original = resolver.find(programId, stage);
        if (original.isEmpty()) {
            diagnostics.add(new Diagnostic(
                    Code.MISSING_STAGE,
                    stage,
                    programId,
                    Optional.empty()
            ));
            return Optional.empty();
        }

        GlslIncludePreprocessor.Result result =
                GlslIncludePreprocessor.preprocess(programId, original.get(), resolver);
        if (!result.successful()) {
            for (GlslIncludePreprocessor.Diagnostic includeDiagnostic : result.diagnostics()) {
                diagnostics.add(new Diagnostic(
                        Code.INCLUDE_PREPROCESSING_FAILED,
                        stage,
                        programId,
                        Optional.of(includeDiagnostic)
                ));
            }
            return Optional.empty();
        }

        return Optional.of(new StageSource(
                stage,
                result.source().orElseThrow(),
                result.sourceMap()
        ));
    }

    public record Program(
            ShaderResourceId id,
            StageSource vertex,
            StageSource fragment
    ) {
        public Program {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(vertex, "vertex");
            Objects.requireNonNull(fragment, "fragment");
            if (vertex.stage() != ShaderStage.VERTEX || fragment.stage() != ShaderStage.FRAGMENT) {
                throw new IllegalArgumentException("Program stages must be vertex then fragment");
            }
        }
    }

    public record StageSource(
            ShaderStage stage,
            String source,
            List<GlslIncludePreprocessor.SourceLocation> sourceMap
    ) {
        public StageSource {
            Objects.requireNonNull(stage, "stage");
            Objects.requireNonNull(source, "source");
            sourceMap = List.copyOf(sourceMap);
        }
    }

    public record Diagnostic(
            Code code,
            ShaderStage stage,
            ShaderResourceId programId,
            Optional<GlslIncludePreprocessor.Diagnostic> includeDiagnostic
    ) {
        public Diagnostic {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(stage, "stage");
            Objects.requireNonNull(programId, "programId");
            Objects.requireNonNull(includeDiagnostic, "includeDiagnostic");
            if ((code == Code.MISSING_STAGE) == includeDiagnostic.isPresent()) {
                throw new IllegalArgumentException("Diagnostic payload does not match its code");
            }
        }
    }

    public enum Code {
        MISSING_STAGE,
        INCLUDE_PREPROCESSING_FAILED
    }

    public record Result(Optional<Program> program, List<Diagnostic> diagnostics) {
        public Result {
            Objects.requireNonNull(program, "program");
            diagnostics = List.copyOf(diagnostics);
            if (program.isPresent() && !diagnostics.isEmpty()) {
                throw new IllegalArgumentException("Successful preprocessing cannot contain diagnostics");
            }
            if (program.isEmpty() && diagnostics.isEmpty()) {
                throw new IllegalArgumentException("Failed preprocessing must contain diagnostics");
            }
        }

        public boolean successful() {
            return program.isPresent();
        }
    }
}
