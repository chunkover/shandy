package dev.chunkover.shandy.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Beginner-friendly entry point for installing a world-to-screen post-processing effect.
 *
 * <p>The current runtime supports exactly one built-in fullscreen effect per
 * installation. Effect chaining will become available after ping-pong targets
 * are implemented; unsupported chains are rejected rather than silently
 * producing incomplete output.</p>
 */
public final class PostProcessing {
    private static final AtomicReference<Backend> BACKEND = new AtomicReference<>();

    private PostProcessing() {
    }

    /** Installs the loader-owned backend. Intended for Shandy's platform bootstrap. */
    public static void installBackend(Backend backend) {
        Objects.requireNonNull(backend, "backend");
        Backend current = BACKEND.get();
        if (current == backend) {
            return;
        }
        if (!BACKEND.compareAndSet(null, backend)) {
            throw new IllegalStateException("A Shandy post-processing backend is already installed");
        }
    }

    /** Starts building a post-processing installation. */
    public static Builder create() {
        return new Builder();
    }

    /** Loader-specific operation that installs an already validated fullscreen plan. */
    @FunctionalInterface
    public interface Backend {
        AutoCloseable install(FullscreenEffectPlan plan);
    }

    public static final class Builder {
        private final List<RenderEffect> effects = new ArrayList<>();

        private Builder() {
        }

        /** Adds an effect in execution order. */
        public Builder add(RenderEffect effect) {
            effects.add(Objects.requireNonNull(effect, "effect"));
            return this;
        }

        /**
         * Resolves and installs the configured effects.
         *
         * @throws IllegalStateException if no loader backend is installed or no effects were added
         * @throws UnsupportedOperationException if the current runtime cannot execute the requested effects
         */
        public Session enable() {
            if (effects.isEmpty()) {
                throw new IllegalStateException("Add at least one effect before enabling post-processing");
            }

            RenderPipeline pipeline = RenderPipelines.create()
                    .source(RenderSource.WORLD)
                    .effect(effects.getFirst())
                    .output(RenderTarget.SCREEN)
                    .build();
            if (effects.size() > 1) {
                throw new UnsupportedOperationException(
                        "Multiple effects require ping-pong render targets, which are not implemented yet");
            }

            EffectResolution resolution = EffectPlans.resolve(pipeline);
            if (resolution.plan().isEmpty()) {
                throw new UnsupportedOperationException(
                        "No bundled shader is available for effect(s): " + resolution.unsupportedEffectIds());
            }
            FullscreenEffectPlan fullscreen = FullscreenEffectPlans.resolve(
                    resolution.plan().orElseThrow()).orElseThrow(() ->
                    new UnsupportedOperationException("The requested pipeline shape is not supported"));

            Backend backend = BACKEND.get();
            if (backend == null) {
                throw new IllegalStateException(
                        "No Shandy loader backend is installed; initialize Shandy on Fabric or NeoForge first");
            }
            try {
                return new Session(Objects.requireNonNull(
                        backend.install(fullscreen), "backend returned a null session"));
            } catch (RuntimeException | Error failure) {
                throw failure;
            }
        }
    }

    /** Handle for an installed effect; close it to stop applying the effect. */
    public static final class Session implements AutoCloseable {
        private final AutoCloseable delegate;
        private final AtomicBoolean closed = new AtomicBoolean();

        private Session(AutoCloseable delegate) {
            this.delegate = delegate;
        }

        @Override
        public void close() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            try {
                delegate.close();
            } catch (RuntimeException | Error failure) {
                throw failure;
            } catch (Exception failure) {
                throw new IllegalStateException("Failed to close post-processing session", failure);
            }
        }
    }
}
