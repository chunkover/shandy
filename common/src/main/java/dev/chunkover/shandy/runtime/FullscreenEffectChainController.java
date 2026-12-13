package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.EffectParameterBlock;
import dev.chunkover.shandy.api.FullscreenEffectChainPlan;
import dev.chunkover.shandy.api.RenderPassProfile;
import dev.chunkover.shandy.api.ShaderResourceId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Loader-neutral, frame-scoped orchestration for an ordered fullscreen chain.
 *
 * <p>All programs are registered before the listener becomes visible. Every
 * frame acquires every required pipeline before recording the first pass, so
 * a partially-ready chain is skipped rather than partially rendered.</p>
 */
public final class FullscreenEffectChainController<S, P, A extends AutoCloseable>
        implements AutoCloseable {
    private final Backend<S, P, A> backend;
    private final FullscreenEffectChainPlan plan;
    private final AutoCloseable registration;
    private boolean closed;

    private FullscreenEffectChainController(
            Backend<S, P, A> backend,
            FullscreenEffectChainPlan plan
    ) {
        this.backend = Objects.requireNonNull(backend, "backend");
        this.plan = Objects.requireNonNull(plan, "plan");

        for (FullscreenEffectChainPlan.Pass pass : plan.passes()) {
            backend.registerProgram(pass.effect().program(), RenderPassProfile.FULLSCREEN_COLOR, !pass.effect().parameters().isEmpty());
        }
        backend.registerProgram(plan.compositeProgram(), RenderPassProfile.COLOR_ONLY, false);

        AutoCloseable candidate = null;
        try {
            candidate = Objects.requireNonNull(
                    backend.registerFrameListener(this::renderFrame),
                    "backend returned a null frame-listener registration"
            );
            registration = candidate;
        } catch (RuntimeException | Error failure) {
            closeAfterFailure(candidate, failure);
            throw failure;
        }
    }

    public static <S, P, A extends AutoCloseable> FullscreenEffectChainController<S, P, A> install(
            Backend<S, P, A> backend,
            FullscreenEffectChainPlan plan
    ) {
        return new FullscreenEffectChainController<>(backend, plan);
    }

    public FullscreenEffectChainPlan plan() {
        return plan;
    }

    private void renderFrame(S snapshot) {
        if (closed) {
            return;
        }

        List<Lease<P>> leases = new ArrayList<>(plan.passes().size());
        Lease<P> composite = null;
        A sampler = null;
        Throwable primary = null;
        try {
            // Acquire all generations before drawing: never leave a partial chain.
            for (FullscreenEffectChainPlan.Pass pass : plan.passes()) {
                Optional<? extends Lease<P>> acquired =
                        backend.tryAcquirePipeline(pass.effect().program());
                if (acquired.isEmpty()) {
                    return;
                }
                leases.add(acquired.orElseThrow());
            }

            Optional<? extends Lease<P>> compositeAcquired =
                    backend.tryAcquirePipeline(plan.compositeProgram());
            if (compositeAcquired.isEmpty()) {
                return;
            }
            composite = compositeAcquired.orElseThrow();
            sampler = backend.createSampler();

            for (int index = 0; index < plan.passes().size(); index++) {
                FullscreenEffectChainPlan.Pass pass = plan.passes().get(index);
                backend.renderPass(snapshot, pass, leases.get(index), sampler, pass.effect().parameters());
            }
            backend.composite(snapshot, plan.finalBuffer(), composite, sampler);
        } catch (RuntimeException | Error failure) {
            primary = failure;
            throw failure;
        } catch (Exception failure) {
            primary = failure;
            throw new IllegalStateException("Fullscreen chain execution failed", failure);
        } finally {
            Throwable cleanup = null;
            if (sampler != null) {
                try {
                    sampler.close();
                } catch (Exception | Error failure) {
                    cleanup = append(cleanup, failure);
                }
            }
            if (composite != null) {
                try {
                    composite.close();
                } catch (Exception | Error failure) {
                    cleanup = append(cleanup, failure);
                }
            }
            for (int index = leases.size() - 1; index >= 0; index--) {
                try {
                    leases.get(index).close();
                } catch (Exception | Error failure) {
                    cleanup = append(cleanup, failure);
                }
            }
            if (cleanup != null) {
                if (primary != null) {
                    primary.addSuppressed(cleanup);
                } else if (cleanup instanceof Error error) {
                    throw error;
                } else if (cleanup instanceof RuntimeException runtime) {
                    throw runtime;
                } else {
                    throw new IllegalStateException(
                            "Failed to release fullscreen chain resources", cleanup
                    );
                }
            }
        }
    }

    private static Throwable append(Throwable accumulated, Throwable next) {
        if (accumulated == null) {
            return next;
        }
        accumulated.addSuppressed(next);
        return accumulated;
    }

    private static void closeAfterFailure(AutoCloseable registration, Throwable original) {
        if (registration == null) {
            return;
        }
        try {
            registration.close();
        } catch (Exception | Error cleanupFailure) {
            original.addSuppressed(cleanupFailure);
        }
    }

    /**
     * Unregisters the callback. A failed unregister remains retryable: the
     * controller is marked closed only after the backend confirms success.
     */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        try {
            registration.close();
            closed = true;
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException("Failed to unregister fullscreen chain listener", failure);
        }
    }

    public interface Backend<S, P, A extends AutoCloseable> {
        void registerProgram(ShaderResourceId id, RenderPassProfile profile, boolean parameterized);

        Optional<? extends Lease<P>> tryAcquirePipeline(ShaderResourceId id);

        A createSampler();

        void renderPass(
                S snapshot,
                FullscreenEffectChainPlan.Pass pass,
                Lease<P> pipeline,
                A sampler,
                EffectParameterBlock parameters
        );

        void composite(
                S snapshot,
                FullscreenEffectChainPlan.Buffer finalBuffer,
                Lease<P> pipeline,
                A sampler
        );

        AutoCloseable registerFrameListener(Consumer<S> listener);
    }

    public interface Lease<P> extends AutoCloseable {
        P value();

        @Override
        void close();
    }
}
