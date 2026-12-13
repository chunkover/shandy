package dev.chunkover.shandy.runtime;

import java.util.Objects;

/**
 * Base implementation for lifecycle-managed loader backends.
 *
 * <p>All lifecycle methods are render-thread confined. Subclasses own the
 * platform registrations and GPU resources and must make {@code onShutdown}
 * safe after partial initialization and safe to retry after a failed cleanup.</p>
 */
public abstract class AbstractRenderBackend implements RenderBackend {
    private final BackendLifecycle lifecycle = new BackendLifecycle();
    private final BackendCapabilities capabilities;
    private final RenderThreadExecutor renderThreadExecutor;

    protected AbstractRenderBackend(
            BackendCapabilities capabilities,
            RenderThreadExecutor renderThreadExecutor
    ) {
        this.capabilities = Objects.requireNonNull(capabilities, "capabilities");
        this.renderThreadExecutor =
                Objects.requireNonNull(renderThreadExecutor, "renderThreadExecutor");
    }

    /**
     * Initializes platform registrations and resources.
     *
     * <p>If this method fails, {@link #close()} will still invoke
     * {@link #onShutdown()} so partially initialized state can be released.</p>
     */
    protected abstract void onInitialize() throws Exception;

    /**
     * Releases every resource/registration acquired by {@link #onInitialize()}.
     *
     * <p>This method must tolerate partial initialization and should be
     * idempotent. If it fails, the backend remains FAILED and a later close
     * call may retry cleanup.</p>
     */
    protected abstract void onShutdown() throws Exception;

    /**
     * Initializes this backend on the rendering thread.
     */
    public final void initialize() {
        renderThreadExecutor.assertRenderThread();
        lifecycle.transitionTo(BackendState.INITIALIZING);

        try {
            onInitialize();
            lifecycle.transitionTo(BackendState.READY);
        } catch (Throwable failure) {
            lifecycle.transitionTo(BackendState.FAILED);
            throw propagate("Backend initialization failed", failure);
        }
    }

    @Override
    public final BackendState state() {
        return lifecycle.state();
    }

    @Override
    public final BackendCapabilities capabilities() {
        return capabilities;
    }

    @Override
    public final RenderThreadExecutor renderThreadExecutor() {
        return renderThreadExecutor;
    }

    /**
     * Releases backend-owned resources on the rendering thread.
     *
     * <p>Calling close on an uninitialized backend is a no-op. Cleanup failure
     * leaves the backend in FAILED so callers can inspect the failure and
     * retry cleanup.</p>
     */
    @Override
    public final void close() {
        renderThreadExecutor.assertRenderThread();
        if (lifecycle.state() == BackendState.UNINITIALIZED) {
            return;
        }

        lifecycle.transitionTo(BackendState.SHUTTING_DOWN);
        try {
            onShutdown();
            lifecycle.transitionTo(BackendState.UNINITIALIZED);
        } catch (Throwable failure) {
            lifecycle.transitionTo(BackendState.FAILED);
            throw propagate("Backend shutdown failed", failure);
        }
    }

    private static RuntimeException propagate(String message, Throwable failure) {
        if (failure instanceof Error error) {
            throw error;
        }
        if (failure instanceof RuntimeException runtimeException) {
            return runtimeException;
        }
        return new IllegalStateException(message, failure);
    }
}
