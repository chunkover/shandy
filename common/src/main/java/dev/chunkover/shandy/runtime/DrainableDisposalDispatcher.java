package dev.chunkover.shandy.runtime;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Tracks render-thread disposal tasks and submitted GPU work so shutdown can
 * wait until both have drained before stopping the underlying dispatcher.
 *
 * <p>Call {@link #acquireWork()} before starting work that may later enqueue
 * completion cleanup. Once {@link #beginShutdown()} is called, new work is
 * rejected, but cleanup tasks remain admissible while an existing work lease
 * or disposal task is outstanding.</p>
 *
 * <p>The delegate is responsible for executing tasks on the required resource
 * owner thread. This class tracks ordering; it does not create a render thread
 * or make an arbitrary executor thread-safe. Disposal failures are retained
 * and make the shutdown stage fail after all admitted work has drained.</p>
 */
public final class DrainableDisposalDispatcher implements Consumer<Runnable> {
    private final Consumer<Runnable> delegate;
    private final RenderThreadExecutor renderThreadExecutor;
    private final CompletableFuture<Void> drained = new CompletableFuture<>();
    private int activeWork;
    private int pendingTasks;
    private boolean shutdownRequested;
    private Throwable disposalFailure;

    public DrainableDisposalDispatcher(Consumer<Runnable> delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.renderThreadExecutor = null;
    }

    /**
     * Creates a dispatcher that uses the supplied render-thread executor and
     * observes asynchronous scheduling failures as well as task failures.
     */
    public DrainableDisposalDispatcher(RenderThreadExecutor renderThreadExecutor) {
        this.renderThreadExecutor = Objects.requireNonNull(renderThreadExecutor, "renderThreadExecutor");
        this.delegate = null;
    }

    /** Acquires a work reference before starting a submission or other async GPU operation. */
    public synchronized WorkLease acquireWork() {
        if (shutdownRequested) {
            throw new IllegalStateException("Disposal dispatcher is shutting down; new GPU work is rejected");
        }
        activeWork++;
        return new WorkLease(this);
    }

    /**
     * Stops admission of new work and returns a stage completed after every
     * previously acquired work lease and every queued disposal task is drained.
     * The stage completes exceptionally if any admitted disposal task failed.
     */
    public synchronized CompletionStage<Void> beginShutdown() {
        shutdownRequested = true;
        completeIfDrained();
        return drained;
    }

    public synchronized int activeWorkCount() {
        return activeWork;
    }

    public synchronized int pendingTaskCount() {
        return pendingTasks;
    }

    @Override
    public void accept(Runnable task) {
        Objects.requireNonNull(task, "task");
        synchronized (this) {
            if (shutdownRequested && activeWork == 0 && pendingTasks == 0) {
                throw new IllegalStateException("Disposal dispatcher has already drained");
            }
            pendingTasks++;
        }

        AtomicBoolean completed = new AtomicBoolean();
        Runnable tracked = () -> {
            if (!completed.compareAndSet(false, true)) return;
            Throwable failure = null;
            try {
                task.run();
            } catch (RuntimeException | Error taskFailure) {
                failure = taskFailure;
                throw taskFailure;
            } finally {
                finishTask(failure);
            }
        };
        try {
            if (renderThreadExecutor == null) {
                delegate.accept(tracked);
            } else {
                CompletableFuture<Void> dispatch = Objects.requireNonNull(
                        renderThreadExecutor.submit(tracked), "render-thread executor returned null future");
                dispatch.whenComplete((ignored, dispatchFailure) -> {
                    if (dispatchFailure != null && completed.compareAndSet(false, true)) {
                        finishTask(unwrap(dispatchFailure));
                    }
                });
            }
        } catch (RuntimeException | Error failure) {
            if (completed.compareAndSet(false, true)) finishTask(failure);
            throw failure;
        }
    }

    private static Throwable unwrap(Throwable failure) {
        if (failure instanceof java.util.concurrent.CompletionException completion
                && completion.getCause() != null) return completion.getCause();
        return failure;
    }

    private synchronized void releaseWork() {
        if (activeWork <= 0) {
            throw new IllegalStateException("Disposal dispatcher work reference underflow");
        }
        activeWork--;
        completeIfDrained();
    }

    private synchronized void finishTask(Throwable failure) {
        if (pendingTasks <= 0) {
            throw new IllegalStateException("Disposal dispatcher task count underflow");
        }
        pendingTasks--;
        if (failure != null) {
            if (disposalFailure == null) {
                disposalFailure = failure;
            } else if (disposalFailure != failure) {
                disposalFailure.addSuppressed(failure);
            }
        }
        completeIfDrained();
    }

    private void completeIfDrained() {
        if (shutdownRequested && activeWork == 0 && pendingTasks == 0) {
            if (disposalFailure == null) drained.complete(null);
            else drained.completeExceptionally(disposalFailure);
        }
    }

    public static final class WorkLease implements AutoCloseable {
        private final DrainableDisposalDispatcher owner;
        private final AtomicBoolean closed = new AtomicBoolean();

        private WorkLease(DrainableDisposalDispatcher owner) {
            this.owner = owner;
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) owner.releaseWork();
        }
    }
}
