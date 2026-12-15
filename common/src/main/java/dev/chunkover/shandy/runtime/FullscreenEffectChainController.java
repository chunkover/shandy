package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.Shandy;
import dev.chunkover.shandy.api.EffectParameterBlock;
import dev.chunkover.shandy.api.EffectDefinition;
import dev.chunkover.shandy.api.FullscreenEffectChainPlan;
import dev.chunkover.shandy.api.PostProcessing;
import dev.chunkover.shandy.api.RenderEffect;
import dev.chunkover.shandy.api.RenderPassProfile;
import dev.chunkover.shandy.api.ShaderResourceId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Loader-neutral, frame-scoped orchestration for an ordered fullscreen chain.
 *
 * <p>All programs are registered before the listener becomes visible. Every
 * frame acquires every required pipeline before recording the first pass, so
 * a partially-ready chain is skipped rather than partially rendered.</p>
 */
public final class FullscreenEffectChainController<S, P, A extends AutoCloseable>
        implements AutoCloseable, PostProcessing.ParameterUpdatable {
    private final Backend<S, P, A> backend;
    private final FullscreenEffectChainPlan plan;
    private final AutoCloseable registration;
    private final List<AutoCloseable> programRegistrations;
    private final AtomicReference<List<EffectParameterBlock>> parameterBlocks;
    private volatile boolean closed;

    private FullscreenEffectChainController(
            Backend<S, P, A> backend,
            FullscreenEffectChainPlan plan
    ) {
        this.backend = Objects.requireNonNull(backend, "backend");
        this.plan = Objects.requireNonNull(plan, "plan");
        this.parameterBlocks = new AtomicReference<>(
                plan.passes().stream().map(pass -> pass.effect().parameters()).toList());

        List<AutoCloseable> acquired = new ArrayList<>();
        AutoCloseable candidate = null;
        try {
            java.util.LinkedHashMap<ShaderResourceId, RegistrationSpec> unique = new java.util.LinkedHashMap<>();
            for (FullscreenEffectChainPlan.Pass pass : plan.passes()) {
                addRegistration(unique, pass.effect().program(), new RegistrationSpec(
                        RenderPassProfile.FULLSCREEN_COLOR, !pass.effect().parameters().isEmpty()));
            }
            addRegistration(unique, plan.compositeProgram(),
                    new RegistrationSpec(RenderPassProfile.COLOR_ONLY, false));
            for (var entry : unique.entrySet()) {
                RegistrationSpec spec = entry.getValue();
                acquired.add(Objects.requireNonNull(backend.acquireProgram(
                        entry.getKey(), spec.profile(), spec.parameterized()),
                        "program registration for " + entry.getKey()));
            }
            candidate = Objects.requireNonNull(
                    backend.registerFrameListener(this::renderFrame),
                    "backend returned a null frame-listener registration"
            );
            this.programRegistrations = List.copyOf(acquired);
            registration = candidate;
        } catch (RuntimeException | Error failure) {
            closeAfterFailure(candidate, failure);
            for (int index = acquired.size() - 1; index >= 0; index--) {
                closeAfterFailure(acquired.get(index), failure);
            }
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

    /**
     * Validates and atomically publishes new parameter blocks. Program identity,
     * pass count, and order are immutable for the lifetime of this controller.
     */
    @Override
    public void updateParameters(List<RenderEffect> effects) {
        Objects.requireNonNull(effects, "effects");
        if (closed) {
            throw new IllegalStateException("Fullscreen effect chain is closed");
        }
        if (effects.size() != plan.passes().size()) {
            throw new IllegalArgumentException("Expected " + plan.passes().size()
                    + " effects but received " + effects.size());
        }

        List<EffectParameterBlock> candidate = new ArrayList<>(effects.size());
        for (int index = 0; index < effects.size(); index++) {
            RenderEffect effect = Objects.requireNonNull(effects.get(index), "effect");
            FullscreenEffectChainPlan.Pass installed = plan.passes().get(index);
            if (!installed.effect().effect().id().equals(effect.id())) {
                throw new IllegalArgumentException("Effect at index " + index + " must remain "
                        + installed.effect().effect().id() + "; received " + effect.id());
            }
            EffectDefinition definition = Shandy.findEffect(effect.id()).orElseThrow(() ->
                    new IllegalArgumentException("Effect is no longer registered: " + effect.id()));
            candidate.add(definition.pack(effect));
        }
        parameterBlocks.set(List.copyOf(candidate));
    }

    private void renderFrame(S snapshot) {
        if (closed) {
            return;
        }

        // One immutable snapshot guarantees that all passes in this frame use
        // one coherent parameter generation even if another thread updates it.
        List<EffectParameterBlock> frameParameters = parameterBlocks.get();
        List<Lease<P>> leases = new ArrayList<>(plan.passes().size());
        Lease<P> composite = null;
        A sampler = null;
        Throwable primary = null;
        try {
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
                backend.renderPass(snapshot, pass, leases.get(index), sampler, frameParameters.get(index));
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
                    throw new IllegalStateException("Failed to release fullscreen chain resources", cleanup);
                }
            }
        }
    }

    private static Throwable append(Throwable accumulated, Throwable next) {
        if (accumulated == null) return next;
        accumulated.addSuppressed(next);
        return accumulated;
    }

    private static void closeAfterFailure(AutoCloseable registration, Throwable original) {
        if (registration == null) return;
        try {
            registration.close();
        } catch (Exception | Error cleanupFailure) {
            original.addSuppressed(cleanupFailure);
        }
    }

    /**
     * Removes the frame listener and releases this session's shader-program
     * registration leases. Loader backends that own GPU resources require this
     * method to be called on Minecraft's render thread.
     */
    @Override
    public void close() {
        if (closed) return;
        try {
            registration.close();
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException("Failed to unregister fullscreen frame listener", failure);
        }
        closed = true;
        Throwable failure = null;
        for (int index = programRegistrations.size() - 1; index >= 0; index--) {
            try {
                programRegistrations.get(index).close();
            } catch (Exception | Error closeFailure) {
                if (failure == null) failure = closeFailure;
                else if (failure != closeFailure) failure.addSuppressed(closeFailure);
            }
        }
        if (failure instanceof RuntimeException runtimeFailure) throw runtimeFailure;
        if (failure instanceof Error errorFailure) throw errorFailure;
        if (failure != null) throw new IllegalStateException(
                "Failed to release fullscreen chain registrations", failure);
    }

    private static void addRegistration(
            java.util.Map<ShaderResourceId, RegistrationSpec> registrations,
            ShaderResourceId id,
            RegistrationSpec candidate
    ) {
        RegistrationSpec previous = registrations.putIfAbsent(id, candidate);
        if (previous != null && !previous.equals(candidate)) {
            throw new IllegalArgumentException("Conflicting registration metadata for shader program " + id);
        }
    }

    private record RegistrationSpec(RenderPassProfile profile, boolean parameterized) {}

    public interface Backend<S, P, A extends AutoCloseable> {
        void registerProgram(ShaderResourceId id, RenderPassProfile profile, boolean parameterized);
        default AutoCloseable acquireProgram(
                ShaderResourceId id, RenderPassProfile profile, boolean parameterized) {
            registerProgram(id, profile, parameterized);
            return () -> {};
        }
        Optional<? extends Lease<P>> tryAcquirePipeline(ShaderResourceId id);
        A createSampler();
        void renderPass(S snapshot, FullscreenEffectChainPlan.Pass pass, Lease<P> pipeline,
                        A sampler, EffectParameterBlock parameters);
        void composite(S snapshot, FullscreenEffectChainPlan.Buffer finalBuffer, Lease<P> pipeline, A sampler);
        AutoCloseable registerFrameListener(Consumer<S> listener);
    }

    public interface Lease<P> extends AutoCloseable {
        P value();
        @Override void close();
    }
}
