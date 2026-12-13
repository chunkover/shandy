package dev.chunkover.shandy.runtime;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import java.util.function.Function;

/**
 * Coordinates the boundary between asynchronous shader compilation and
 * thread-affine pipeline finalization.
 *
 * <p>The compilation source remains alive until the compilation future reaches
 * a terminal state. The source is then closed before the pending result is
 * finalized on the supplied executor. A {@code null} finalization result is
 * represented as {@link Optional#empty()}, matching Minecraft's
 * {@code CompiledRenderPipeline.Pending.NULL} failure sentinel.</p>
 *
 * <p>This class does not choose an executor. Platform adapters must supply the
 * executor on which their graphics backend permits finalization (normally
 * Minecraft's render/reload executor).</p>
 */
public final class PipelineCompilationCoordinator {
    private PipelineCompilationCoordinator() {
    }

    /**
     * Starts thread-affine compilation setup on the supplied executor and
     * flattens the future returned by the setup operation.
     *
     * <p>The supplier itself is never invoked on the caller thread. Executor
     * rejection, synchronous setup failure, and asynchronous compilation
     * failure are propagated to the returned future.</p>
     */
    public static <T> CompletableFuture<T> startOn(
            Executor setupExecutor,
            Supplier<? extends CompletableFuture<T>> starter
    ) {
        Objects.requireNonNull(setupExecutor, "setupExecutor");
        Objects.requireNonNull(starter, "starter");
        CompletableFuture<T> result = new CompletableFuture<>();
        try {
            setupExecutor.execute(() -> {
                final CompletableFuture<T> started;
                try {
                    started = Objects.requireNonNull(
                            starter.get(), "compilation starter returned a null future");
                } catch (Throwable failure) {
                    result.completeExceptionally(failure);
                    return;
                }
                started.whenComplete((value, failure) -> {
                    if (failure == null) {
                        result.complete(value);
                    } else {
                        result.completeExceptionally(failure);
                    }
                });
            });
        } catch (Throwable failure) {
            result.completeExceptionally(failure);
        }
        return result;
    }


    /**
     * Closes the shader source after compilation completes, then finalizes the
     * pending pipeline on {@code finalizationExecutor}.
     *
     * @param compilation the asynchronous compilation operation
     * @param shaderSource the source provider whose lifetime covers compilation
     * @param finalizationExecutor executor required by the graphics backend
     * @param finalizer one-shot operation that converts a pending result into a
     *                  compiled pipeline; it may return {@code null} on failure
     * @return a future containing the compiled pipeline, or empty when the
     *         backend reports an unsuccessful compilation
     */
    public static <P, C> CompletableFuture<Optional<C>> finalizeOn(
            CompletableFuture<P> compilation,
            AutoCloseable shaderSource,
            Executor finalizationExecutor,
            Function<? super P, ? extends C> finalizer
    ) {
        Objects.requireNonNull(compilation, "compilation");
        Objects.requireNonNull(shaderSource, "shaderSource");
        Objects.requireNonNull(finalizationExecutor, "finalizationExecutor");
        Objects.requireNonNull(finalizer, "finalizer");

        CompletableFuture<P> sourceReleased = compilation.handle((pending, failure) -> {
            Throwable completionFailure = closeSource(shaderSource, failure);
            if (completionFailure != null) {
                throw new CompletionException(completionFailure);
            }
            return pending;
        });

        return sourceReleased.thenApplyAsync(
                pending -> Optional.ofNullable(finalizer.apply(pending)),
                finalizationExecutor
        );
    }

    private static Throwable closeSource(AutoCloseable source, Throwable failure) {
        try {
            source.close();
        } catch (Throwable closeFailure) {
            if (failure == null) {
                return closeFailure;
            }
            if (failure != closeFailure) {
                failure.addSuppressed(closeFailure);
            }
        }
        return failure;
    }
}
