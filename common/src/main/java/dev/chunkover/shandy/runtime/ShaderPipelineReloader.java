package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * Connects one immutable shader-source generation to preprocessing,
 * backend compilation, and stale-safe pipeline publication.
 *
 * <p>The compiler adapter is responsible for returning a future that completes
 * only after all work using the supplied program has stopped. The source
 * snapshot lease is retained until that future reaches a terminal state.
 * Compilation and publication thread affinity remain the responsibility of
 * the backend compiler and {@link PipelineReloadCoordinator} executors.</p>
 *
 * @param <T> compiled, closeable backend pipeline
 */
public final class ShaderPipelineReloader<T extends AutoCloseable> implements AutoCloseable {
    private final ShaderSourceRepository sources;
    private final PipelineReloadCoordinator<T> publication;
    private final Function<ShaderProgramPreprocessor.Program, CompletableFuture<Optional<T>>> compiler;
    private final AtomicBoolean closed = new AtomicBoolean();

    public ShaderPipelineReloader(
            ShaderSourceRepository sources,
            PipelineReloadCoordinator<T> publication,
            Function<ShaderProgramPreprocessor.Program, CompletableFuture<Optional<T>>> compiler
    ) {
        this.sources = Objects.requireNonNull(sources, "sources");
        this.publication = Objects.requireNonNull(publication, "publication");
        this.compiler = Objects.requireNonNull(compiler, "compiler");
    }

    /**
     * Preprocesses and compiles the requested program from one leased source
     * generation, then submits the result for newest-request-wins publication.
     *
     * <p>Every attempt supersedes older pending work, including attempts that
     * fail during preprocessing or synchronous compiler setup. Preprocessing
     * failures are returned as diagnostics and do not disturb the currently
     * published pipeline. Compiler failures complete the future exceptionally
     * and likewise leave the current pipeline untouched. Calls are serialized
     * through compiler-future creation so concurrent invocation order is stable.</p>
     */
    public synchronized CompletableFuture<ReloadResult> reload(ShaderResourceId programId) {
        Objects.requireNonNull(programId, "programId");
        ensureOpen();
        // A reload attempt supersedes older work even when preprocessing or
        // compiler setup fails before a compilation future can be submitted.
        // Synchronization preserves invocation order across concurrent callers.
        publication.invalidatePending();

        ShaderSourceRepository.SnapshotLease lease = sources.acquire();
        ShaderProgramPreprocessor.Result prepared =
                ShaderProgramPreprocessor.preprocess(programId, lease.snapshot());
        if (!prepared.successful()) {
            lease.close();
            return CompletableFuture.completedFuture(
                    new ReloadResult(false, prepared.diagnostics()));
        }

        CompletableFuture<Optional<T>> compilation;
        try {
            compilation = Objects.requireNonNull(
                    compiler.apply(prepared.program().orElseThrow()),
                    "compiler returned a null future"
            );
        } catch (RuntimeException | Error failure) {
            try {
                lease.close();
            } catch (RuntimeException | Error closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            return CompletableFuture.failedFuture(failure);
        }

        CompletableFuture<Optional<T>> leasedCompilation =
                compilation.whenComplete((ignored, failure) -> lease.close());
        try {
            return publication.submit(leasedCompilation)
                    .thenApply(published -> new ReloadResult(published, List.of()));
        } catch (RuntimeException | Error failure) {
            // The compilation still owns the lease and will release it when it
            // completes, even if publication has already been closed.
            return CompletableFuture.failedFuture(failure);
        }
    }

    /** Invalidates all outstanding compilation requests without closing this reloader. */
    public synchronized void invalidatePending() {
        ensureOpen();
        publication.invalidatePending();
    }

    @Override
    public synchronized void close() {
        if (closed.compareAndSet(false, true)) {
            publication.close();
        }
    }

    private void ensureOpen() {
        if (closed.get()) {
            throw new IllegalStateException("Shader pipeline reloader is closed");
        }
    }

    public record ReloadResult(
            boolean published,
            List<ShaderProgramPreprocessor.Diagnostic> diagnostics
    ) {
        public ReloadResult {
            diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
            if (published && !diagnostics.isEmpty()) {
                throw new IllegalArgumentException("Published reload cannot contain preprocessing diagnostics");
            }
        }

        public boolean preprocessingSuccessful() {
            return diagnostics.isEmpty();
        }
    }
}
