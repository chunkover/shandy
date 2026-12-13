package dev.chunkover.shandy.runtime;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Publishes only the result of the newest completed pipeline compilation.
 *
 * <p>Compilation may happen concurrently. Publication is serialized on the
 * supplied executor, and request generations prevent a slow, obsolete reload
 * from replacing a newer pipeline. Empty or failed compilations leave the
 * currently published pipeline untouched.</p>
 *
 * <p>This coordinator does not own or close the cache. Close the coordinator
 * before closing its cache. Candidate pipelines discarded as stale are
 * released through the supplied disposal dispatcher.</p>
 *
 * @param <T> compiled pipeline type
 */
public final class PipelineReloadCoordinator<T extends AutoCloseable> implements AutoCloseable {
    private final Object lock = new Object();
    private final PipelineCache<T> cache;
    private final Executor publicationExecutor;
    private final Consumer<Runnable> disposalDispatcher;
    private long latestRequest;
    private boolean closed;

    public PipelineReloadCoordinator(
            PipelineCache<T> cache,
            Executor publicationExecutor,
            Consumer<Runnable> disposalDispatcher
    ) {
        this.cache = Objects.requireNonNull(cache, "cache");
        this.publicationExecutor = Objects.requireNonNull(publicationExecutor, "publicationExecutor");
        this.disposalDispatcher = Objects.requireNonNull(disposalDispatcher, "disposalDispatcher");
    }

    /**
     * Submits a compilation. A later submission or {@link #invalidatePending()}
     * makes this request obsolete, even if its compilation completes later.
     *
     * @return true if a compiled pipeline was published; false for an empty or
     *         obsolete result
     */
    public CompletableFuture<Boolean> submit(CompletableFuture<Optional<T>> compilation) {
        Objects.requireNonNull(compilation, "compilation");
        final long request;
        synchronized (lock) {
            ensureOpen();
            latestRequest = Math.incrementExact(latestRequest);
            request = latestRequest;
        }

        CompletableFuture<Boolean> result = new CompletableFuture<>();
        compilation.whenComplete((candidate, failure) -> {
            try {
                publicationExecutor.execute(() -> finish(request, candidate, failure, result));
            } catch (RuntimeException dispatchFailure) {
                disposeCandidate(candidate, dispatchFailure);
                result.completeExceptionally(dispatchFailure);
            }
        });
        return result;
    }

    /** Marks every currently pending compilation obsolete without closing the coordinator. */
    public void invalidatePending() {
        synchronized (lock) {
            ensureOpen();
            latestRequest = Math.incrementExact(latestRequest);
        }
    }

    private void finish(
            long request,
            Optional<T> candidate,
            Throwable failure,
            CompletableFuture<Boolean> result
    ) {
        synchronized (lock) {
            if (closed || request != latestRequest) {
                try {
                    disposeCandidate(candidate, null);
                    result.complete(false);
                } catch (RuntimeException | Error disposalFailure) {
                    result.completeExceptionally(disposalFailure);
                }
                return;
            }
            if (failure != null) {
                try {
                    disposeCandidate(candidate, failure);
                } catch (RuntimeException | Error disposalFailure) {
                    failure.addSuppressed(disposalFailure);
                }
                result.completeExceptionally(unwrap(failure));
                return;
            }
            if (candidate == null) {
                result.completeExceptionally(
                        new NullPointerException("Compilation completed with a null Optional"));
                return;
            }
            if (candidate.isEmpty()) {
                result.complete(false);
                return;
            }

            // replace() publishes before disposing the previous generation.
            // If previous-generation disposal fails, the candidate is already
            // owned by the cache and must not be closed here.
            try {
                cache.replace(candidate.get());
                result.complete(true);
            } catch (RuntimeException | Error publishFailure) {
                result.completeExceptionally(publishFailure);
            }
        }
    }

    private void disposeCandidate(Optional<T> candidate, Throwable primaryFailure) {
        if (candidate == null || candidate.isEmpty()) {
            return;
        }
        try {
            disposalDispatcher.accept(() -> closeCandidate(candidate.get()));
        } catch (RuntimeException | Error disposalFailure) {
            if (primaryFailure != null) {
                primaryFailure.addSuppressed(disposalFailure);
            } else {
                throw disposalFailure;
            }
        }
    }

    private static void closeCandidate(AutoCloseable candidate) {
        try {
            candidate.close();
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException("Failed to dispose obsolete compiled pipeline", failure);
        }
    }

    private static Throwable unwrap(Throwable failure) {
        if (failure instanceof CompletionException completion && completion.getCause() != null) {
            return completion.getCause();
        }
        return failure;
    }

    @Override
    public void close() {
        synchronized (lock) {
            if (closed) {
                return;
            }
            closed = true;
            latestRequest = Math.incrementExact(latestRequest);
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Pipeline reload coordinator is closed");
        }
    }
}
