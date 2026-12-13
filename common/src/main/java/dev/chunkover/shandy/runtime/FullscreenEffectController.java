package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.EffectParameterBlock;
import dev.chunkover.shandy.api.FullscreenEffectPlan;
import dev.chunkover.shandy.api.RenderPassProfile;
import dev.chunkover.shandy.api.ShaderResourceId;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Owns the callback and per-frame resources needed to execute one resolved
 * fullscreen effect plan.
 *
 * <p>This class contains the loader-independent orchestration only. A loader
 * supplies program registration, pipeline leases, sampler creation, and the
 * two draw operations through {@link Backend}. All methods and callbacks are
 * expected to run on the graphics thread.</p>
 *
 * <p>Only one effect pass and one composite pass are supported by the current
 * adapter contract. The controller deliberately does not retain callback-
 * scoped snapshots or pipeline leases between frames.</p>
 */
public final class FullscreenEffectController<S, P, A extends AutoCloseable>
        implements AutoCloseable {
    private final Backend<S, P, A> backend;
    private final FullscreenEffectPlan plan;
    private final AutoCloseable listenerRegistration;
    private boolean closed;

    private FullscreenEffectController(
            Backend<S, P, A> backend,
            FullscreenEffectPlan plan
    ) {
        this.backend = Objects.requireNonNull(backend, "backend");
        this.plan = Objects.requireNonNull(plan, "plan");

        backend.registerProgram(
                plan.effect().program(), RenderPassProfile.FULLSCREEN_COLOR, !plan.effect().parameters().isEmpty());
        backend.registerProgram(
                plan.compositeProgram(), RenderPassProfile.COLOR_ONLY, false);
        this.listenerRegistration = Objects.requireNonNull(
                backend.registerFrameListener(this::renderFrame),
                "listenerRegistration"
        );
    }

    /**
     * Installs automatic per-frame execution for the supplied resolved plan.
     * Program registration and listener installation must occur on the
     * graphics thread. The backend owns registered programs; closing this
     * controller removes only its frame listener.
     */
    public static <S, P, A extends AutoCloseable> FullscreenEffectController<S, P, A> install(
            Backend<S, P, A> backend,
            FullscreenEffectPlan plan
    ) {
        return new FullscreenEffectController<>(backend, plan);
    }

    /** Returns the immutable plan managed by this controller. */
    public FullscreenEffectPlan plan() {
        return plan;
    }

    private void renderFrame(S snapshot) {
        if (closed) {
            return;
        }

        Optional<? extends Lease<P>> effect = backend.tryAcquirePipeline(plan.effect().program());
        if (effect.isEmpty()) {
            return;
        }

        // Nest the scopes so the effect lease is already protected if acquiring
        // the composite pipeline throws. The inner try-with-resources similarly
        // releases the composite lease if sampler creation or either draw fails.
        try (Lease<P> effectLease = effect.orElseThrow()) {
            Optional<? extends Lease<P>> composite = backend.tryAcquirePipeline(plan.compositeProgram());
            if (composite.isEmpty()) {
                return;
            }

            try (Lease<P> compositeLease = composite.orElseThrow();
                 A sampler = backend.createSampler()) {
                backend.renderEffect(snapshot, effectLease, sampler, plan.effect().parameters());
                backend.composite(snapshot, compositeLease, sampler);
            }
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException("Fullscreen effect frame execution failed", failure);
        }
    }

    /**
     * Removes this controller's callback. Already-running callback work is
     * synchronous and therefore completes before close returns.
     */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        try {
            listenerRegistration.close();
            closed = true;
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException("Failed to unregister fullscreen effect listener", failure);
        }
    }

    /** Loader-specific operations required by the common controller. */
    public interface Backend<S, P, A extends AutoCloseable> {
        /** Registers a program with its required render-pass profile. */
        void registerProgram(ShaderResourceId id, RenderPassProfile profile, boolean parameterized);

        /** Acquires a scoped lease for the latest published pipeline. */
        Optional<? extends Lease<P>> tryAcquirePipeline(ShaderResourceId id);

        /** Creates a sampler owned by the current frame callback. */
        A createSampler();

        void renderEffect(S snapshot, Lease<P> pipeline, A sampler, EffectParameterBlock parameters);

        void composite(S snapshot, Lease<P> pipeline, A sampler);

        /** Registers a synchronous callback and returns its removal handle. */
        AutoCloseable registerFrameListener(Consumer<S> listener);
    }

    /** A scoped reference to one compiled pipeline generation. */
    public interface Lease<P> extends AutoCloseable {
        /** Returns the compiled pipeline while this lease remains open. */
        P value();

        @Override
        void close();
    }
}
