package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ComputeDispatch;
import dev.chunkover.shandy.api.ComputePipelineDescriptor;
import dev.chunkover.shandy.api.ShaderBindingLayout;
import dev.chunkover.shandy.api.UnifiedRenderGraphCompiler;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/**
 * Owns compute shader preparation, native pipeline publication, dispatch
 * batches, and the pipeline lifetime across GPU completion.
 *
 * <p>The runtime starts empty. A backend compiler is injected so common code
 * does not depend on OpenGL, Vulkan, RenderPearl, or loader classes.</p>
 *
 * @param <T> backend-compiled, closeable compute pipeline
 */
public final class ComputePipelineRuntime<T extends AutoCloseable> implements AutoCloseable {
    private final PipelineCache<PipelineEntry<T>> cache;
    private final PipelineReloadCoordinator<PipelineEntry<T>> publication;
    private final ShaderSourceRepository sources;
    private final BiFunction<ComputePipelineDescriptor, ShaderProgramPreprocessor.StageSource,
            CompletableFuture<Optional<T>>> compiler;
    private final ComputeExecutionBackend<T> backend;
    private final Consumer<Runnable> disposalDispatcher;
    private final AtomicBoolean closed = new AtomicBoolean();

    /** Creates a compilation/publication runtime without dispatch support. */
    public ComputePipelineRuntime(
            ShaderSourceRepository sources,
            Executor publicationExecutor,
            Consumer<Runnable> disposalDispatcher,
            BiFunction<ComputePipelineDescriptor, ShaderProgramPreprocessor.StageSource,
                    CompletableFuture<Optional<T>>> compiler
    ) {
        this(sources, publicationExecutor, disposalDispatcher, compiler, null);
    }

    /** Creates a runtime backed by a complete native compute execution provider. */
    public ComputePipelineRuntime(
            ShaderSourceRepository sources,
            Executor publicationExecutor,
            Consumer<Runnable> disposalDispatcher,
            ComputeExecutionBackend<T> backend
    ) {
        this(sources, publicationExecutor, disposalDispatcher,
                Objects.requireNonNull(backend, "backend")::compile, backend);
    }

    private ComputePipelineRuntime(
            ShaderSourceRepository sources,
            Executor publicationExecutor,
            Consumer<Runnable> disposalDispatcher,
            BiFunction<ComputePipelineDescriptor, ShaderProgramPreprocessor.StageSource,
                    CompletableFuture<Optional<T>>> compiler,
            ComputeExecutionBackend<T> backend
    ) {
        this.sources = Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(publicationExecutor, "publicationExecutor");
        Objects.requireNonNull(disposalDispatcher, "disposalDispatcher");
        this.compiler = Objects.requireNonNull(compiler, "compiler");
        this.backend = backend;
        this.disposalDispatcher = disposalDispatcher;
        this.cache = PipelineCache.empty(disposalDispatcher);
        this.publication = new PipelineReloadCoordinator<>(cache, publicationExecutor, disposalDispatcher);
    }

    public Optional<PipelineLease<T>> tryAcquire() {
        ensureOpen();
        return cache.tryAcquire().map(PipelineLease::new);
    }

    public PipelineLease<T> acquire() {
        ensureOpen();
        return new PipelineLease<>(cache.acquire());
    }

    public long generation() {
        ensureOpen();
        return cache.generation();
    }

    /**
     * Preprocesses, validates, compiles, and publishes one compute descriptor.
     * Failed preparation or compilation never replaces the active pipeline.
     */
    public synchronized CompletableFuture<ReloadResult> reload(ComputePipelineDescriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        ensureOpen();
        DrainableDisposalDispatcher.WorkLease reloadWorkLease;
        try {
            reloadWorkLease = disposalDispatcher instanceof DrainableDisposalDispatcher drainable
                    ? drainable.acquireWork() : null;
        } catch (RuntimeException | Error failure) {
            return CompletableFuture.failedFuture(failure);
        }
        try {
            publication.invalidatePending();
        } catch (RuntimeException | Error failure) {
            closeWorkLease(reloadWorkLease, failure);
            return CompletableFuture.failedFuture(failure);
        }

        ShaderSourceRepository.SnapshotLease sourceLease;
        try {
            sourceLease = sources.acquire();
        } catch (RuntimeException | Error failure) {
            closeWorkLease(reloadWorkLease, failure);
            return CompletableFuture.failedFuture(failure);
        }
        ComputePipelinePreparer.Result prepared;
        try {
            prepared = ComputePipelinePreparer.prepare(descriptor, sourceLease.snapshot());
        } catch (RuntimeException | Error failure) {
            closeLease(sourceLease, failure);
            closeWorkLease(reloadWorkLease, failure);
            return CompletableFuture.failedFuture(failure);
        }
        if (!prepared.successful()) {
            try {
                sourceLease.close();
            } catch (RuntimeException | Error failure) {
                closeWorkLease(reloadWorkLease, failure);
                return CompletableFuture.failedFuture(failure);
            }
            closeWorkLease(reloadWorkLease, null);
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
            closeWorkLease(reloadWorkLease, failure);
            return CompletableFuture.failedFuture(failure);
        }

        CompletableFuture<Optional<PipelineEntry<T>>> candidates = compilation.thenApply(candidate -> {
            Objects.requireNonNull(candidate, "compute compiler returned a null Optional");
            return candidate.map(pipeline -> new PipelineEntry<>(descriptor, pipeline));
        });
        CompletableFuture<Optional<PipelineEntry<T>>> leasedCompilation = candidates.handle((candidate, failure) -> {
            Throwable compilationFailure = unwrapCompletionFailure(failure);
            try {
                sourceLease.close();
            } catch (RuntimeException | Error sourceCleanupFailure) {
                if (compilationFailure != null) {
                    addSuppressedSafely(compilationFailure, sourceCleanupFailure);
                } else {
                    disposeCandidate(candidate, sourceCleanupFailure);
                    throw new java.util.concurrent.CompletionException(sourceCleanupFailure);
                }
            }
            if (compilationFailure != null) {
                throw new java.util.concurrent.CompletionException(compilationFailure);
            }
            return candidate;
        });
        try {
            CompletableFuture<ReloadResult> result = publication.submit(leasedCompilation)
                    .thenApply(published -> new ReloadResult(published, List.of(), Optional.empty()));
            if (reloadWorkLease != null) {
                result.whenComplete((ignored, failure) -> closeWorkLease(reloadWorkLease, failure));
            }
            return result;
        } catch (RuntimeException | Error failure) {
            // Submission can race runtime shutdown. If the coordinator rejected
            // the future, it never assumes ownership of a successfully compiled
            // candidate, so retire that candidate here instead of leaking it.
            leasedCompilation.whenComplete((candidate, compilationFailure) -> {
                if (compilationFailure == null) disposeCandidate(candidate, failure);
                else addSuppressedSafely(failure, unwrapCompletionFailure(compilationFailure));
                closeWorkLease(reloadWorkLease, failure);
            });
            return CompletableFuture.failedFuture(failure);
        }
    }

    /** Invalidates pending compilations without retiring the active pipeline. */
    public synchronized void invalidatePending() {
        ensureOpen();
        publication.invalidatePending();
    }

    /**
     * Begins a native dispatch batch using the currently published pipeline.
     * This method is unavailable for compiler-only runtimes.
     */
    public ExecutionScope beginExecution() {
        ensureOpen();
        if (backend == null) {
            throw new UnsupportedOperationException("No native compute execution backend is configured");
        }
        DrainableDisposalDispatcher.WorkLease workLease =
                disposalDispatcher instanceof DrainableDisposalDispatcher drainable
                        ? drainable.acquireWork() : null;
        PipelineLease<T> pipeline = null;
        try {
            pipeline = acquire();
            return new ExecutionScope(pipeline, backend.beginBatch(), workLease);
        } catch (RuntimeException | Error failure) {
            if (pipeline != null) {
                try { pipeline.close(); }
                catch (RuntimeException | Error cleanup) { addSuppressedSafely(failure, cleanup); }
            }
            if (workLease != null) {
                try { workLease.close(); }
                catch (RuntimeException | Error cleanup) { addSuppressedSafely(failure, cleanup); }
            }
            throw failure;
        }
    }

    /**
     * Closes this runtime, stops admission of new compute work, and asynchronously
     * waits for GPU-completion cleanup and nested native-resource disposal.
     *
     * <p>When configured with a {@link DrainableDisposalDispatcher}, the runtime
     * first retires its cache ownership and then begins the dispatcher drain. The
     * returned stage completes only after all previously admitted work and
     * disposal tasks have finished. Keep the dispatcher's render-thread delegate
     * alive until this stage completes; never block that render thread waiting
     * for the stage.</p>
     *
     * <p>For a non-drainable dispatcher, this is equivalent to {@link #close()}
     * and returns an already-completed stage after synchronous retirement.</p>
     */
    public CompletionStage<Void> shutdownAsync() {
        Throwable closeFailure = null;
        try {
            close();
        } catch (RuntimeException | Error failure) {
            closeFailure = failure;
        }

        CompletionStage<Void> drain;
        try {
            drain = disposalDispatcher instanceof DrainableDisposalDispatcher drainable
                    ? drainable.beginShutdown()
                    : CompletableFuture.completedFuture(null);
        } catch (RuntimeException | Error drainFailure) {
            if (closeFailure == null) {
                return CompletableFuture.failedFuture(drainFailure);
            }
            addSuppressedSafely(closeFailure, drainFailure);
            return CompletableFuture.failedFuture(closeFailure);
        }

        if (closeFailure == null) return drain;
        Throwable primaryFailure = closeFailure;
        CompletableFuture<Void> result = new CompletableFuture<>();
        drain.whenComplete((ignored, drainFailure) -> {
            if (drainFailure != null) {
                addSuppressedSafely(primaryFailure, unwrapCompletionFailure(drainFailure));
            }
            result.completeExceptionally(primaryFailure);
        });
        return result;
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

    private void disposeCandidate(Optional<PipelineEntry<T>> candidate, Throwable primaryFailure) {
        if (candidate == null || candidate.isEmpty()) return;
        try {
            disposalDispatcher.accept(() -> closeEntry(candidate.get()));
        } catch (RuntimeException | Error disposalFailure) {
            addSuppressedSafely(primaryFailure, disposalFailure);
        }
    }

    private static void closeEntry(AutoCloseable entry) {
        try {
            entry.close();
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException("Failed to dispose unpublished compute pipeline", failure);
        }
    }

    private static Throwable unwrapCompletionFailure(Throwable failure) {
        if (failure instanceof java.util.concurrent.CompletionException completion
                && completion.getCause() != null) {
            return completion.getCause();
        }
        return failure;
    }

    private static void addSuppressedSafely(Throwable primary, Throwable secondary) {
        if (primary != null && primary != secondary) primary.addSuppressed(secondary);
    }

    private static void closeWorkLease(DrainableDisposalDispatcher.WorkLease lease, Throwable failure) {
        if (lease == null) return;
        try {
            lease.close();
        } catch (RuntimeException | Error closeFailure) {
            addSuppressedSafely(failure, closeFailure);
        }
    }

    private static void closeLease(ShaderSourceRepository.SnapshotLease lease, Throwable failure) {
        try {
            lease.close();
        } catch (RuntimeException | Error closeFailure) {
            addSuppressedSafely(failure, closeFailure);
        }
    }

    private void ensureOpen() {
        if (closed.get()) throw new IllegalStateException("Compute pipeline runtime is closed");
    }

    private static final class PipelineEntry<T extends AutoCloseable> implements AutoCloseable {
        private final ComputePipelineDescriptor descriptor;
        private final T pipeline;

        private PipelineEntry(ComputePipelineDescriptor descriptor, T pipeline) {
            this.descriptor = descriptor;
            this.pipeline = pipeline;
        }

        @Override public void close() {
            try {
                pipeline.close();
            } catch (RuntimeException | Error failure) {
                throw failure;
            } catch (Exception failure) {
                throw new IllegalStateException("Failed to close native compute pipeline", failure);
            }
        }
    }

    /** Scoped reference to one immutable published compute pipeline generation. */
    public static final class PipelineLease<T extends AutoCloseable> implements AutoCloseable {
        private final PipelineCache.Lease<PipelineEntry<T>> lease;
        private final AtomicBoolean closed = new AtomicBoolean();

        private PipelineLease(PipelineCache.Lease<PipelineEntry<T>> lease) {
            this.lease = lease;
        }

        public ComputePipelineDescriptor descriptor() {
            return entry().descriptor;
        }

        public T value() {
            return entry().pipeline;
        }

        private PipelineEntry<T> entry() {
            if (closed.get()) throw new IllegalStateException("Compute pipeline lease is closed");
            return lease.value();
        }

        public long generation() {
            if (closed.get()) throw new IllegalStateException("Compute pipeline lease is closed");
            return lease.generation();
        }

        @Override public void close() {
            if (closed.compareAndSet(false, true)) lease.close();
        }
    }

    /**
     * One native compute batch. Pipeline leases remain held until the backend's
     * completion stage confirms that submitted GPU work has finished.
     */
    public final class ExecutionScope implements AutoCloseable {
        private final PipelineLease<T> pipeline;
        private final ComputeExecutionBackend.Batch<T> batch;
        private final DrainableDisposalDispatcher.WorkLease workLease;
        private boolean submitted;
        private boolean closedScope;

        private ExecutionScope(PipelineLease<T> pipeline, ComputeExecutionBackend.Batch<T> batch,
                DrainableDisposalDispatcher.WorkLease workLease) {
            this.pipeline = Objects.requireNonNull(pipeline, "pipeline");
            this.batch = Objects.requireNonNull(batch, "batch");
            this.workLease = workLease;
        }

        public ComputeDispatch dispatch(
                UnifiedRenderGraphExecutor.PassContext context,
                ComputeDispatch.Extent extent
        ) {
            return dispatch(context, extent, Map.of());
        }

        public ComputeDispatch dispatch(
                UnifiedRenderGraphExecutor.PassContext context,
                ComputeDispatch.Extent extent,
                Map<String, ?> samplers
        ) {
            ensureRecording();
            Objects.requireNonNull(context, "context");
            Objects.requireNonNull(extent, "extent");
            boolean computePass = context.pass().texturePass()
                    .map(pass -> pass.kind() == dev.chunkover.shandy.api.VersionedRenderGraph.PassKind.COMPUTE)
                    .orElse(false)
                    || context.pass().bufferPass()
                    .map(pass -> pass.kind() == dev.chunkover.shandy.api.VersionedBufferGraph.PassKind.COMPUTE)
                    .orElse(false);
            if (!computePass) {
                throw new IllegalArgumentException("Compute pipelines can only dispatch from COMPUTE graph passes");
            }
            ComputePipelineDescriptor descriptor = pipeline.descriptor();
            ComputeDispatch dispatch = descriptor.dispatchFor(extent, backend.limits());
            ShaderBindingResolver.ResolvedBindings bindings =
                    ShaderBindingResolver.resolve(descriptor.bindings(), context,
                            Objects.requireNonNull(samplers, "samplers"));
            batch.dispatch(pipeline.value(), dispatch, bindings);
            return dispatch;
        }

        public void memoryBarrier(Set<ComputeExecutionBackend.Barrier> barriers) {
            ensureRecording();
            Objects.requireNonNull(barriers, "barriers");
            if (barriers.isEmpty() || barriers.stream().anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException("At least one non-null compute barrier is required");
            }
            batch.memoryBarrier(Set.copyOf(barriers));
        }

        /**
         * Submits once. The returned stage represents GPU completion, not just
         * queue submission; the pipeline lease is released when it completes.
         */
        public CompletionStage<Void> submit() {
            return submit(null);
        }

        /**
         * Submits this batch while retaining all graph resource leases until
         * GPU completion. The supplied scope is closed on both successful and
         * failed completion; callers must not close it independently.
         */
        public CompletionStage<Void> submit(UnifiedRenderGraphExecutor.ExecutionScope graphResources) {
            ensureRecording();
            CompletionStage<Void> completion;
            try {
                completion = Objects.requireNonNull(batch.submit(), "compute batch returned null completion");
            } catch (RuntimeException | Error failure) {
                abort(failure, graphResources);
                throw failure;
            }
            submitted = true;
            closedScope = true;
            CompletableFuture<Void> settled = new CompletableFuture<>();
            completion.whenComplete((ignored, completionFailure) -> {
                Runnable cleanup = () -> {
                    Throwable cleanupFailure = null;
                    if (graphResources != null) {
                        try {
                            graphResources.close();
                        } catch (RuntimeException | Error failure) {
                            cleanupFailure = failure;
                        }
                    }
                    try {
                        pipeline.close();
                    } catch (RuntimeException | Error failure) {
                        if (cleanupFailure == null) cleanupFailure = failure;
                        else addSuppressedSafely(cleanupFailure, failure);
                    }
                    if (workLease != null) {
                        try {
                            workLease.close();
                        } catch (RuntimeException | Error failure) {
                            if (cleanupFailure == null) cleanupFailure = failure;
                            else addSuppressedSafely(cleanupFailure, failure);
                        }
                    }

                    if (completionFailure != null) {
                        if (cleanupFailure != null) addSuppressedSafely(completionFailure, cleanupFailure);
                        settled.completeExceptionally(completionFailure);
                    } else if (cleanupFailure != null) {
                        settled.completeExceptionally(cleanupFailure);
                    } else {
                        settled.complete(null);
                    }
                };
                try {
                    // GPU completion may be observed on an arbitrary completion
                    // thread. Graph leases and native pipeline references are
                    // backend-owned resources and must be retired through the
                    // configured render-thread disposal dispatcher.
                    disposalDispatcher.accept(cleanup);
                } catch (RuntimeException | Error dispatchFailure) {
                    if (completionFailure != null) addSuppressedSafely(completionFailure, dispatchFailure);
                    settled.completeExceptionally(completionFailure != null ? completionFailure : dispatchFailure);
                }
            });
            try {
                batch.close();
            } catch (RuntimeException | Error closeFailure) {
                return settled.handle((ignored, completionFailure) -> {
                    if (completionFailure != null) {
                        addSuppressedSafely(completionFailure, closeFailure);
                        throw new java.util.concurrent.CompletionException(completionFailure);
                    }
                    throw closeFailure;
                });
            }
            return settled;
        }

        private void ensureRecording() {
            if (closedScope || submitted) {
                throw new IllegalStateException("Compute execution scope is no longer recording");
            }
        }

        private void abort(Throwable primary) {
            abort(primary, null);
        }

        private void abort(Throwable primary, UnifiedRenderGraphExecutor.ExecutionScope graphResources) {
            closedScope = true;
            try {
                batch.close();
            } catch (RuntimeException | Error closeFailure) {
                addSuppressedSafely(primary, closeFailure);
            }
            if (graphResources != null) {
                try {
                    graphResources.close();
                } catch (RuntimeException | Error closeFailure) {
                    addSuppressedSafely(primary, closeFailure);
                }
            }
            try {
                pipeline.close();
            } catch (RuntimeException | Error closeFailure) {
                addSuppressedSafely(primary, closeFailure);
            }
            if (workLease != null) {
                try { workLease.close(); }
                catch (RuntimeException | Error closeFailure) { addSuppressedSafely(primary, closeFailure); }
            }
        }

        @Override
        public void close() {
            if (closedScope) return;
            closedScope = true;
            Throwable failure = null;
            try {
                batch.close();
            } catch (RuntimeException | Error closeFailure) {
                failure = closeFailure;
            }
            try {
                pipeline.close();
            } catch (RuntimeException | Error closeFailure) {
                if (failure == null) failure = closeFailure;
                else addSuppressedSafely(failure, closeFailure);
            }
            if (workLease != null) {
                try { workLease.close(); }
                catch (RuntimeException | Error closeFailure) {
                    if (failure == null) failure = closeFailure;
                    else addSuppressedSafely(failure, closeFailure);
                }
            }
            if (failure instanceof RuntimeException runtimeFailure) throw runtimeFailure;
            if (failure instanceof Error errorFailure) throw errorFailure;
        }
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
