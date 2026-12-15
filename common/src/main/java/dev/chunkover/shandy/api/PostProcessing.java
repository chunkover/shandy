package dev.chunkover.shandy.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/** Beginner-friendly entry point for installing world-to-screen post-processing effects. */
public final class PostProcessing {
    private static final AtomicReference<Backend> BACKEND = new AtomicReference<>();
    private static final AtomicReference<ChainBackend> CHAIN_BACKEND = new AtomicReference<>();

    private PostProcessing() {}

    /** Installs the loader-owned single-effect backend. */
    public static void installBackend(Backend backend) {
        Objects.requireNonNull(backend, "backend");
        Backend current = BACKEND.get();
        if (current == backend) return;
        if (!BACKEND.compareAndSet(null, backend)) {
            throw new IllegalStateException("A Shandy post-processing backend is already installed");
        }
    }

    /** Installs the loader-owned ordered-chain backend. */
    public static void installChainBackend(ChainBackend backend) {
        Objects.requireNonNull(backend, "backend");
        ChainBackend current = CHAIN_BACKEND.get();
        if (current == backend) return;
        if (!CHAIN_BACKEND.compareAndSet(null, backend)) {
            throw new IllegalStateException("A Shandy post-processing chain backend is already installed");
        }
    }

    public static Builder create() { return new Builder(); }

    @FunctionalInterface
    public interface Backend {
        AutoCloseable install(FullscreenEffectPlan plan);
    }

    @FunctionalInterface
    public interface ChainBackend {
        AutoCloseable install(FullscreenEffectChainPlan plan);
    }

    /** Optional capability implemented by sessions that support live parameter updates. */
    public interface ParameterUpdatable {
        /** Atomically replaces parameter values for the already-installed effects. */
        void updateParameters(List<RenderEffect> effects);
    }

    /** Capability for replacing the complete ordered chain without replacing its session listener. */
    public interface EffectChainUpdatable {
        void updateEffects(FullscreenEffectChainPlan replacement);
    }

    /** Capability for updating logical effect parameters after internal pass expansion. */
    public interface EffectChainParameterUpdatable {
        void updateEffectParameters(FullscreenEffectChainPlan replacement);
    }

    public static final class Builder {
        private final List<RenderEffect> effects = new ArrayList<>();
        private Builder() {}

        /** Adds an effect in execution order. */
        public Builder add(RenderEffect effect) {
            effects.add(Objects.requireNonNull(effect, "effect"));
            return this;
        }

        /** Resolves and installs a single effect or ordered effect chain. */
        public Session enable() {
            if (effects.isEmpty()) {
                throw new IllegalStateException("Add at least one effect before enabling post-processing");
            }

            EffectPlan plan = resolveEffects(effects);
            if (effects.size() == 1) {
                var fullscreen = FullscreenEffectPlans.resolve(plan);
                if (fullscreen.isPresent()) {
                    Backend backend = BACKEND.get();
                    if (backend == null) {
                        throw new IllegalStateException(
                                "No Shandy loader backend is installed; initialize Shandy on Fabric or NeoForge first");
                    }
                    return new Session(Objects.requireNonNull(
                            backend.install(fullscreen.orElseThrow()), "backend returned a null session"));
                }
            }

            FullscreenEffectChainPlan chain = FullscreenEffectPlans.resolveChain(plan).orElseThrow(() ->
                    new UnsupportedOperationException("The requested effect-chain pipeline shape is not supported"));
            ChainBackend backend = CHAIN_BACKEND.get();
            if (backend == null) {
                throw new IllegalStateException(
                        "No Shandy loader chain backend is installed; initialize Shandy on Fabric or NeoForge first");
            }
            return new Session(Objects.requireNonNull(
                    backend.install(chain), "chain backend returned a null session"));
        }
    }

    private static EffectPlan resolveEffects(List<RenderEffect> effects) {
        RenderPipelines.Builder builder = RenderPipelines.create().source(RenderSource.WORLD);
        for (RenderEffect effect : effects) builder.effect(Objects.requireNonNull(effect, "effect"));
        EffectResolution resolution = EffectPlans.resolve(builder.output(RenderTarget.SCREEN).build());
        if (resolution.plan().isEmpty()) {
            throw new UnsupportedOperationException(
                    "No bundled shader is available for effect(s): " + resolution.unsupportedEffectIds());
        }
        return resolution.plan().orElseThrow();
    }

    /** Handle for an installed effect chain; close it to stop applying effects. */
    public static final class Session implements AutoCloseable {
        private final AutoCloseable delegate;
        private boolean closed;
        Session(AutoCloseable delegate) { this.delegate = delegate; }

        /**
         * Updates parameter values without recompiling shaders. Effect count,
         * IDs, and order must match the currently installed chain.
         */
        public synchronized void updateParameters(List<RenderEffect> effects) {
            if (closed) throw new IllegalStateException("Post-processing session is closed");
            Objects.requireNonNull(effects, "effects");
            if (delegate instanceof EffectChainParameterUpdatable chainUpdatable) {
                FullscreenEffectChainPlan replacement = FullscreenEffectPlans.resolveChain(resolveEffects(effects))
                        .orElseThrow(() -> new UnsupportedOperationException(
                                "The requested parameter update is not supported"));
                chainUpdatable.updateEffectParameters(replacement);
                return;
            }
            if (!(delegate instanceof ParameterUpdatable updatable)) {
                throw new UnsupportedOperationException(
                        "This post-processing backend does not support live parameter updates");
            }
            updatable.updateParameters(List.copyOf(effects));
        }

        /**
         * Replaces the complete ordered effect chain. New programs are registered
         * before publication; the previous generation remains active if validation
         * or registration fails. This operation requires the render thread.
         */
        public synchronized void updateEffects(List<RenderEffect> effects) {
            if (closed) throw new IllegalStateException("Post-processing session is closed");
            Objects.requireNonNull(effects, "effects");
            if (!(delegate instanceof EffectChainUpdatable updatable)) {
                throw new UnsupportedOperationException(
                        "This post-processing backend does not support live effect-chain replacement");
            }
            if (effects.isEmpty()) {
                throw new IllegalArgumentException("A replacement effect chain must not be empty");
            }
            FullscreenEffectChainPlan replacement = FullscreenEffectPlans.resolveChain(resolveEffects(effects))
                    .orElseThrow(() -> new UnsupportedOperationException(
                            "The requested replacement chain is not supported"));
            updatable.updateEffects(replacement);
        }

        /** Closes the backend session; failed teardown remains retryable. */
        @Override public synchronized void close() {
            if (closed) return;
            try {
                delegate.close();
                closed = true;
            } catch (RuntimeException | Error failure) {
                throw failure;
            } catch (Exception failure) {
                throw new IllegalStateException("Failed to close post-processing session", failure);
            }
        }
    }
}
