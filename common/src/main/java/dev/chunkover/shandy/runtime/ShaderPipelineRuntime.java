package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Owns the cache, reload coordinator, and source-to-pipeline reloader for one
 * backend program.
 *
 * <p>The runtime starts with an empty cache: callers may construct it before
 * resource loading or the first successful compilation. Render code should
 * use {@link #tryAcquire()} and skip the effect while no pipeline is ready.
 * The source repository is borrowed and remains owned by the loader resource
 * integration.</p>
 *
 * <p>Close this runtime on the graphics thread (or provide a disposal
 * dispatcher that schedules native pipeline destruction there). Closing
 * invalidates pending requests before retiring the published cache.</p>
 *
 * @param <T> compiled, closeable backend pipeline
 */
public final class ShaderPipelineRuntime<T extends AutoCloseable> implements AutoCloseable {
    private final PipelineCache<T> cache;
    private final ShaderPipelineReloader<T> reloader;
    private final AtomicBoolean closed = new AtomicBoolean();

    public ShaderPipelineRuntime(
            ShaderSourceRepository sources,
            Executor publicationExecutor,
            Consumer<Runnable> disposalDispatcher,
            Function<ShaderProgramPreprocessor.Program, CompletableFuture<Optional<T>>> compiler
    ) {
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(publicationExecutor, "publicationExecutor");
        Objects.requireNonNull(disposalDispatcher, "disposalDispatcher");
        Objects.requireNonNull(compiler, "compiler");

        cache = new PipelineCache<>(disposalDispatcher);
        PipelineReloadCoordinator<T> publication = new PipelineReloadCoordinator<>(
                cache, publicationExecutor, disposalDispatcher);
        reloader = new ShaderPipelineReloader<>(sources, publication, compiler);
    }

    /** Attempts to acquire the currently published pipeline, if any. */
    public Optional<PipelineCache.Lease<T>> tryAcquire() {
        ensureOpen();
        return cache.tryAcquire();
    }

    /** Acquires the current pipeline or fails if initial compilation has not succeeded. */
    public PipelineCache.Lease<T> acquire() {
        ensureOpen();
        return cache.acquire();
    }

    /** Returns the current cache generation (zero until the first publication). */
    public long generation() {
        ensureOpen();
        return cache.generation();
    }

    /** Preprocesses, compiles, and publishes the requested shader program. */
    public CompletableFuture<ShaderPipelineReloader.ReloadResult> reload(ShaderResourceId programId) {
        ensureOpen();
        return reloader.reload(programId);
    }

    /** Invalidates outstanding compilation attempts without discarding the current pipeline. */
    public void invalidatePending() {
        ensureOpen();
        reloader.invalidatePending();
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }

        Throwable failure = null;
        try {
            reloader.close();
        } catch (RuntimeException | Error closeFailure) {
            failure = closeFailure;
        }
        try {
            cache.close();
        } catch (RuntimeException | Error closeFailure) {
            if (failure == null) {
                failure = closeFailure;
            } else if (failure != closeFailure) {
                failure.addSuppressed(closeFailure);
            }
        }
        if (failure instanceof RuntimeException runtimeFailure) {
            throw runtimeFailure;
        }
        if (failure instanceof Error errorFailure) {
            throw errorFailure;
        }
    }

    private void ensureOpen() {
        if (closed.get()) {
            throw new IllegalStateException("Shader pipeline runtime is closed");
        }
    }
}
