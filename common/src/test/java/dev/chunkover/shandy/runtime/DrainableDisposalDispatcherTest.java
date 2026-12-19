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
}
