package dev.chunkover.shandy.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class PipelineCompilationCoordinatorTest {
    @Test
    void startsCompilationSetupOnlyOnSuppliedExecutor() throws Exception {
        AtomicReference<Runnable> scheduled = new AtomicReference<>();
        AtomicBoolean started = new AtomicBoolean();
        CompletableFuture<String> compilation = new CompletableFuture<>();

        CompletableFuture<String> result = PipelineCompilationCoordinator.startOn(
                scheduled::set,
                () -> {
                    started.set(true);
                    return compilation;
                });

        assertFalse(started.get());
        assertTrue(scheduled.get() != null);
        scheduled.get().run();
        assertTrue(started.get());
        assertFalse(result.isDone());

        compilation.complete("compiled");
        assertEquals("compiled", result.get(2, TimeUnit.SECONDS));
    }

    @Test
    void propagatesSynchronousSetupFailure() {
        IllegalStateException failure = new IllegalStateException("setup failed");
        CompletableFuture<String> result = PipelineCompilationCoordinator.startOn(
                Runnable::run,
                () -> {
                    throw failure;
                });

        ExecutionException exception = assertThrows(ExecutionException.class, result::get);
        assertEquals(failure, exception.getCause());
    }

    @Test
    void propagatesSetupExecutorRejection() {
        IllegalStateException rejection = new IllegalStateException("executor stopped");
        CompletableFuture<String> result = PipelineCompilationCoordinator.startOn(
                task -> {
                    throw rejection;
                },
                () -> CompletableFuture.completedFuture("unreachable"));

        ExecutionException exception = assertThrows(ExecutionException.class, result::get);
        assertEquals(rejection, exception.getCause());
    }

    @Test
    void closesSourceBeforeFinalizingOnSuppliedExecutor() throws Exception {
        AtomicBoolean sourceClosed = new AtomicBoolean();
        AtomicReference<String> finalizationThread = new AtomicReference<>();
        ExecutorService finalizationExecutor = Executors.newSingleThreadExecutor(r ->
                new Thread(r, "shandy-finalization-test"));

        try {
            CompletableFuture<Optional<String>> result = PipelineCompilationCoordinator.finalizeOn(
                    CompletableFuture.completedFuture("pending"),
                    () -> sourceClosed.set(true),
                    finalizationExecutor,
                    pending -> {
                        assertTrue(sourceClosed.get());
                        finalizationThread.set(Thread.currentThread().getName());
                        return pending + "-compiled";
                    });

            assertEquals(Optional.of("pending-compiled"), result.get(2, TimeUnit.SECONDS));
            assertEquals("shandy-finalization-test", finalizationThread.get());
        } finally {
            finalizationExecutor.shutdownNow();
        }
    }

    @Test
    void representsNullFinalizationAsEmpty() throws Exception {
        AtomicBoolean sourceClosed = new AtomicBoolean();

        CompletableFuture<Optional<String>> result = PipelineCompilationCoordinator.finalizeOn(
                CompletableFuture.completedFuture("pending"),
                () -> sourceClosed.set(true),
                Runnable::run,
                pending -> null);

        assertEquals(Optional.empty(), result.get(2, TimeUnit.SECONDS));
        assertTrue(sourceClosed.get());
    }

    @Test
    void closesSourceAndSkipsFinalizationWhenCompilationFails() {
        AtomicBoolean sourceClosed = new AtomicBoolean();
        AtomicBoolean finalized = new AtomicBoolean();
        CompletableFuture<String> compilation = new CompletableFuture<>();
        compilation.completeExceptionally(new IllegalStateException("compile failed"));

        CompletableFuture<Optional<String>> result = PipelineCompilationCoordinator.finalizeOn(
                compilation,
                () -> sourceClosed.set(true),
                Runnable::run,
                pending -> {
                    finalized.set(true);
                    return pending;
                });

        assertThrows(ExecutionException.class, result::get);
        assertTrue(sourceClosed.get());
        assertFalse(finalized.get());
    }

    @Test
    void preservesCompilationFailureWhenSourceCloseAlsoFails() {
        IllegalStateException compileFailure = new IllegalStateException("compile failed");
        CompletableFuture<String> compilation = new CompletableFuture<>();
        compilation.completeExceptionally(compileFailure);

        CompletableFuture<Optional<String>> result = PipelineCompilationCoordinator.finalizeOn(
                compilation,
                () -> {
                    throw new IllegalArgumentException("source close failed");
                },
                Runnable::run,
                pending -> pending);

        ExecutionException exception = assertThrows(ExecutionException.class, result::get);
        Throwable cause = exception.getCause();
        assertTrue(cause == compileFailure || cause.getCause() == compileFailure);
        assertEquals(1, compileFailure.getSuppressed().length);
        assertEquals("source close failed", compileFailure.getSuppressed()[0].getMessage());
    }
}
