package dev.chunkover.shandy.runtime;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Render-thread executor adapter backed by platform-provided thread detection
 * and task dispatch.
 *
 * <p>The dispatcher decides whether tasks submitted from the render thread
 * execute inline or are queued. The returned future completes after the task
 * finishes, or exceptionally if dispatch or execution fails.</p>
 */
public final class DelegatingRenderThreadExecutor implements RenderThreadExecutor {
    private final BooleanSupplier renderThreadCheck;
    private final Consumer<Runnable> dispatcher;

    public DelegatingRenderThreadExecutor(
            BooleanSupplier renderThreadCheck,
            Consumer<Runnable> dispatcher
    ) {
        this.renderThreadCheck = Objects.requireNonNull(renderThreadCheck, "renderThreadCheck");
        this.dispatcher = Objects.requireNonNull(dispatcher, "dispatcher");
    }

    @Override
    public boolean isRenderThread() {
        return renderThreadCheck.getAsBoolean();
    }

    @Override
    public CompletableFuture<Void> submit(Runnable task) {
        Objects.requireNonNull(task, "task");
        CompletableFuture<Void> completion = new CompletableFuture<>();

        try {
            dispatcher.accept(() -> {
                try {
                    task.run();
                    completion.complete(null);
                } catch (Throwable failure) {
                    completion.completeExceptionally(failure);
                }
            });
        } catch (Throwable failure) {
            completion.completeExceptionally(failure);
        }

        return completion;
    }
}
