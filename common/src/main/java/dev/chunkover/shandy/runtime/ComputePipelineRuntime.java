package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ComputePipelineDescriptor;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/**
 * Owns an empty-to-populated cache for one compute pipeline descriptor.
 *
 * <p>Resource reloads preprocess and validate the compute source before
 * invoking the backend compiler. Publication is newest-request-wins, and
 * replaced native pipelines remain alive while dispatch leases are held.</p>
 *
 * @param <T> backend-compiled, closeable compute pipeline
 */
public final class ComputePipelineRuntime<T extends AutoCloseable> implements AutoCloseable {
    private final PipelineCache<T> cache;
    private final PipelineReloadCoordinator<T> publication;
    private final ShaderSourceRepository sources;
    private final BiFunction<ComputePipelineDescriptor, ShaderProgramPreprocessor.StageSource,
            CompletableFuture<Optional<T>>> compiler;
    private final AtomicBoolean closed = new AtomicBoolean();

    public ComputePipelineRuntime(
            ShaderSourceRepository sources,
            Executor publicationExecutor,
            Consumer<Runnable> disposalDispatcher,
            BiFunction<ComputePipelineDescriptor, ShaderProgramPreprocessor.StageSource,
                    CompletableFuture<Optional<T>>> compiler
    ) {
        this.sources = Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(publicationExecutor, "publicationExecutor");
        Objects.requireNonNull(disposalDispatcher, "disposalDispatcher");
        this.compiler = Objects.requireNonNull(compiler, "compiler");
        this.cache = PipelineCache.empty(disposalDispatcher);
        this.publication = new PipelineReloadCoordinator<>(cache, publicationExecutor, disposalDispatcher);
    }

    /** Acquires the active native pipeline for a dispatch, if one is published. */
    public Optional<PipelineCache.Lease<T>> tryAcquire() {
        ensureOpen();
        return cache.tryAcquire();
    }

    public PipelineCache.Lease<T> acquire() {
        ensureOpen();
        return cache.acquire();
    }

    public long generation() {
        ensureOpen();
        return cache.generation();
    }

    /**
     * Preprocesses, validates, compiles, and publishes one compute descriptor.
     * A failed preparation leaves the currently published pipeline untouched.
     */
    public synchronized CompletableFuture<ReloadResult> reload(ComputePipelineDescriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        ensureOpen();
        publication.invalidatePending();

        ShaderSourceRepository.SnapshotLease sourceLease = sources.acquire();
        ComputePipelinePreparer.Result prepared;
        try {
            prepared = ComputePipelinePreparer.prepare(descriptor, sourceLease.snapshot());
        } catch (RuntimeException | Error failure) {
            closeLease(sourceLease, failure);
            return CompletableFuture.failedFuture(failure);
        }
        if (!prepared.successful()) {
            sourceLease.close();
            return CompletableFuture.completedFuture(new ReloadResult(false,
                    prepared.preprocessingDiagnostics(), prepared.validationDiagnostic()));
        }

        CompletableFuture<Optional<T>> compilation;
        try {
            compilation = Objects.requireNonNull(
                    compiler.apply(descriptor, prepared.source().orElseThrow()),
                    "compute compiler returned a null future");
        } catch (RuntimeException | Error failure) {
            closeLease(sourceLease, failure);
            return CompletableFuture.failedFuture(failure);
        }

        CompletableFuture<Optional<T>> leasedCompilation =
                compilation.whenComplete((ignored, failure) -> sourceLease.close());
        try {
            return publication.submit(leasedCompilation)
                    .thenApply(published -> new ReloadResult(published, List.of(), Optional.empty()));
        } catch (RuntimeException | Error failure) {
            // The compilation retains its source lease until it reaches a terminal state.
            return CompletableFuture.failedFuture(failure);
        }
    }

    /** Invalidates pending compilations without retiring the active pipeline. */
    public synchronized void invalidatePending() {
        ensureOpen();
        publication.invalidatePending();
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        Throwable failure = null;
        try {
            publication.close();
        } catch (RuntimeException | Error closeFailure) {
            failure = closeFailure;
        }
        try {
            cache.close();
        } catch (RuntimeException | Error closeFailure) {
            if (failure == null) failure = closeFailure;
            else if (failure != closeFailure) failure.addSuppressed(closeFailure);
        }
        if (failure instanceof RuntimeException runtimeFailure) throw runtimeFailure;
        if (failure instanceof Error errorFailure) throw errorFailure;
    }

    private static void closeLease(ShaderSourceRepository.SnapshotLease lease, Throwable failure) {
        try {
            lease.close();
        } catch (RuntimeException | Error closeFailure) {
            failure.addSuppressed(closeFailure);
        }
    }

    private void ensureOpen() {
        if (closed.get()) throw new IllegalStateException("Compute pipeline runtime is closed");
    }

    public record ReloadResult(
            boolean published,
            List<ComputeShaderPreprocessor.Diagnostic> preprocessingDiagnostics,
            Optional<ComputeShaderValidator.Diagnostic> validationDiagnostic
    ) {
        public ReloadResult {
            preprocessingDiagnostics = List.copyOf(
                    Objects.requireNonNull(preprocessingDiagnostics, "preprocessingDiagnostics"));
            Objects.requireNonNull(validationDiagnostic, "validationDiagnostic");
            if (published && (!preprocessingDiagnostics.isEmpty() || validationDiagnostic.isPresent())) {
                throw new IllegalArgumentException("Published compute pipeline cannot contain diagnostics");
            }
            if (!preprocessingDiagnostics.isEmpty() && validationDiagnostic.isPresent()) {
                throw new IllegalArgumentException("Only one compute preparation failure kind is allowed");
            }
        }

        public boolean preparationSuccessful() {
            return preprocessingDiagnostics.isEmpty() && validationDiagnostic.isEmpty();
        }
    }
}
