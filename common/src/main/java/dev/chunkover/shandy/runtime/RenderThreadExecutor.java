package dev.chunkover.shandy.runtime;

import java.util.concurrent.CompletableFuture;

/**
 * Schedules work on the thread that owns the active rendering context.
 *
 * <p>The rendering thread must not be assumed to be the Java main thread.
 * Implementations must document whether submitted tasks may run inline and
 * how pending tasks are handled during backend shutdown.</p>
 */
public interface RenderThreadExecutor {
    /**
     * Returns whether the calling thread currently owns the rendering context.
     */
    boolean isRenderThread();

    /**
     * Schedules a task on the rendering thread.
     *
     * @param task task to execute
     * @return a future completed when the task finishes, exceptionally if it fails
     */
    CompletableFuture<Void> submit(Runnable task);

    /**
     * Fails fast when an operation is invoked from the wrong thread.
     */
    default void assertRenderThread() {
        if (!isRenderThread()) {
            throw new IllegalStateException("This operation must run on the render thread");
        }
    }
}
