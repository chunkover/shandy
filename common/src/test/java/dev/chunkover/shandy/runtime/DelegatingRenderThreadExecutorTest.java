package dev.chunkover.shandy.runtime;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class DelegatingRenderThreadExecutorTest {
    @Test
    void delegatesThreadDetection() {
        AtomicBoolean onRenderThread = new AtomicBoolean(true);
        DelegatingRenderThreadExecutor executor =
                new DelegatingRenderThreadExecutor(onRenderThread::get, Runnable::run);

        assertTrue(executor.isRenderThread());
        onRenderThread.set(false);
        assertFalse(executor.isRenderThread());
    }

    @Test
    void completesAfterDispatchedTaskRuns() {
        Queue<Runnable> queue = new ArrayDeque<>();
        DelegatingRenderThreadExecutor executor =
                new DelegatingRenderThreadExecutor(() -> false, queue::add);
        AtomicBoolean executed = new AtomicBoolean();

        var completion = executor.submit(() -> executed.set(true));

        assertFalse(completion.isDone());
        assertFalse(executed.get());
        assertEquals(1, queue.size());

        queue.remove().run();

        assertTrue(completion.isDone());
        assertFalse(completion.isCompletedExceptionally());
        assertTrue(executed.get());
    }

    @Test
    void reportsTaskFailureThroughFuture() {
        IllegalStateException failure = new IllegalStateException("task failed");
        DelegatingRenderThreadExecutor executor =
                new DelegatingRenderThreadExecutor(() -> true, Runnable::run);

        var completion = executor.submit(() -> {
            throw failure;
        });

        CompletionException thrown = assertThrows(
                CompletionException.class, completion::join);
        assertSame(failure, thrown.getCause());
    }

    @Test
    void reportsDispatchFailureThroughFuture() {
        IllegalStateException failure = new IllegalStateException("dispatch failed");
        DelegatingRenderThreadExecutor executor =
                new DelegatingRenderThreadExecutor(() -> false, task -> {
                    throw failure;
                });

        var completion = executor.submit(() -> fail("task must not run"));

        CompletionException thrown = assertThrows(
                CompletionException.class, completion::join);
        assertSame(failure, thrown.getCause());
    }

    @Test
    void rejectsNullDependenciesAndTasks() {
        assertThrows(NullPointerException.class,
                () -> new DelegatingRenderThreadExecutor(null, Runnable::run));
        assertThrows(NullPointerException.class,
                () -> new DelegatingRenderThreadExecutor(() -> true, null));

        DelegatingRenderThreadExecutor executor =
                new DelegatingRenderThreadExecutor(() -> true, Runnable::run);
        assertThrows(NullPointerException.class, () -> executor.submit(null));
    }
}
