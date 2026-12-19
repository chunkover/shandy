package dev.chunkover.shandy.runtime;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.*;

class DrainableDisposalDispatcherTest {
    @Test
    void shutdownFailsWhenQueuedDisposalTaskFails() {
        var queued = new ArrayDeque<Runnable>();
        var dispatcher = new DrainableDisposalDispatcher(queued::add);
        var work = dispatcher.acquireWork();
        var failure = new IllegalStateException("native resource disposal failed");

        dispatcher.accept(() -> { throw failure; });
        var shutdown = dispatcher.beginShutdown();

        assertFalse(shutdown.toCompletableFuture().isDone());
        assertEquals(1, dispatcher.pendingTaskCount());

        assertThrows(IllegalStateException.class, queued.removeFirst()::run);
        work.close();

        var observed = assertThrows(CompletionException.class,
                () -> shutdown.toCompletableFuture().join());
        assertSame(failure, observed.getCause());
        assertEquals(0, dispatcher.activeWorkCount());
        assertEquals(0, dispatcher.pendingTaskCount());
    }

    @Test
    void shutdownAggregatesFailuresFromEveryDisposalTask() {
        var queued = new ArrayDeque<Runnable>();
        var dispatcher = new DrainableDisposalDispatcher(queued::add);
        var first = new IllegalStateException("first disposal failed");
        var second = new IllegalArgumentException("second disposal failed");

        dispatcher.accept(() -> { throw first; });
        dispatcher.accept(() -> { throw second; });
        var shutdown = dispatcher.beginShutdown();

        assertThrows(IllegalStateException.class, queued.removeFirst()::run);
        assertThrows(IllegalArgumentException.class, queued.removeFirst()::run);

        var observed = assertThrows(CompletionException.class,
                () -> shutdown.toCompletableFuture().join());
        assertSame(first, observed.getCause());
        assertArrayEquals(new Throwable[]{second}, first.getSuppressed());
        assertEquals(0, dispatcher.pendingTaskCount());
    }

    @Test
    void synchronousDispatchFailureIsAlsoReportedByShutdown() {
        var failure = new IllegalStateException("render dispatcher rejected task");
        var dispatcher = new DrainableDisposalDispatcher(task -> {
            throw failure;
        });

        assertThrows(IllegalStateException.class, () -> dispatcher.accept(() -> fail("must not run")));
        var shutdown = dispatcher.beginShutdown();

        var observed = assertThrows(CompletionException.class,
                () -> shutdown.toCompletableFuture().join());
        assertSame(failure, observed.getCause());
        assertEquals(0, dispatcher.pendingTaskCount());
    }
    @Test
    void asynchronousRenderThreadDispatchRejectionFailsShutdownInsteadOfHanging() {
        var failure = new IllegalStateException("client event loop rejected disposal");
        RenderThreadExecutor executor = new RenderThreadExecutor() {
            @Override public boolean isRenderThread() { return false; }
            @Override public java.util.concurrent.CompletableFuture<Void> submit(Runnable task) {
                return java.util.concurrent.CompletableFuture.failedFuture(failure);
            }
        };
        var dispatcher = new DrainableDisposalDispatcher(executor);

        dispatcher.accept(() -> fail("rejected task must not run"));
        assertEquals(0, dispatcher.pendingTaskCount());

        var shutdown = dispatcher.beginShutdown();
        var observed = assertThrows(CompletionException.class,
                () -> shutdown.toCompletableFuture().join());
        assertSame(failure, observed.getCause());
    }

    @Test
    void renderThreadExecutorRunsDisposalAndCompletesDrainAfterTask() {
        var queued = new ArrayDeque<Runnable>();
        RenderThreadExecutor executor = new RenderThreadExecutor() {
            @Override public boolean isRenderThread() { return false; }
            @Override public java.util.concurrent.CompletableFuture<Void> submit(Runnable task) {
                var completion = new java.util.concurrent.CompletableFuture<Void>();
                queued.add(() -> {
                    try {
                        task.run();
                        completion.complete(null);
                    } catch (RuntimeException | Error failure) {
                        completion.completeExceptionally(failure);
                        throw failure;
                    }
                });
                return completion;
            }
        };
        var dispatcher = new DrainableDisposalDispatcher(executor);
        var disposed = new java.util.concurrent.atomic.AtomicBoolean();

        dispatcher.accept(() -> disposed.set(true));
        var shutdown = dispatcher.beginShutdown();
        assertFalse(shutdown.toCompletableFuture().isDone());
        assertFalse(disposed.get());

        queued.removeFirst().run();

        assertTrue(disposed.get());
        shutdown.toCompletableFuture().join();
        assertEquals(0, dispatcher.pendingTaskCount());
    }

}
