package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.Shandy;
import dev.chunkover.shandy.api.EffectDefinition;
import dev.chunkover.shandy.api.EffectParameterBlock;
import dev.chunkover.shandy.api.FullscreenEffectPlan;
import dev.chunkover.shandy.api.PostProcessing;
import dev.chunkover.shandy.api.RenderEffect;
import dev.chunkover.shandy.api.RenderPassProfile;
import dev.chunkover.shandy.api.ShaderResourceId;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Owns the callback and per-frame resources needed to execute one resolved
 * fullscreen effect plan.
 */
public final class FullscreenEffectController<S, P, A extends AutoCloseable>
        implements AutoCloseable, PostProcessing.ParameterUpdatable {
    private final Backend<S, P, A> backend;
    private final FullscreenEffectPlan plan;
    private final AutoCloseable listenerRegistration;
    private final List<AutoCloseable> programRegistrations;
    private final AtomicReference<EffectParameterBlock> parameters;
    private volatile boolean closed;

    private FullscreenEffectController(Backend<S, P, A> backend, FullscreenEffectPlan plan) {
        this.backend = Objects.requireNonNull(backend, "backend");
        this.plan = Objects.requireNonNull(plan, "plan");
        this.parameters = new AtomicReference<>(plan.effect().parameters());

        List<AutoCloseable> acquired = new java.util.ArrayList<>(2);
        AutoCloseable listener = null;
        try {
            acquired.add(Objects.requireNonNull(backend.acquireProgram(
                    plan.effect().program(), RenderPassProfile.FULLSCREEN_COLOR,
                    !plan.effect().parameters().isEmpty()), "effect program registration"));
            acquired.add(Objects.requireNonNull(backend.acquireProgram(
                    plan.compositeProgram(), RenderPassProfile.COLOR_ONLY, false),
                    "composite program registration"));
            listener = Objects.requireNonNull(
                    backend.registerFrameListener(this::renderFrame), "listenerRegistration");
            this.programRegistrations = List.copyOf(acquired);
            this.listenerRegistration = listener;
        } catch (RuntimeException | Error failure) {
            closeAfterFailure(listener, failure);
            for (int index = acquired.size() - 1; index >= 0; index--) {
                closeAfterFailure(acquired.get(index), failure);
            }
            throw failure;
        }
    }

    public static <S, P, A extends AutoCloseable> FullscreenEffectController<S, P, A> install(
            Backend<S, P, A> backend, FullscreenEffectPlan plan) {
        return new FullscreenEffectController<>(backend, plan);
    }

    public FullscreenEffectPlan plan() {
        return plan;
    }

    /** Replaces the one effect's values without recompiling its shader pipeline. */
    @Override
    public void updateParameters(List<RenderEffect> effects) {
        Objects.requireNonNull(effects, "effects");
        if (closed) throw new IllegalStateException("Fullscreen effect session is closed");
        if (effects.size() != 1) {
            throw new IllegalArgumentException("Expected exactly one effect parameter descriptor");
        }
        RenderEffect effect = Objects.requireNonNull(effects.getFirst(), "effect");
        String installedId = plan.effect().effect().id();
        if (!installedId.equals(effect.id())) {
            throw new IllegalArgumentException("Installed effect must remain " + installedId
                    + "; received " + effect.id());
        }
        EffectDefinition definition = Shandy.findEffect(effect.id()).orElseThrow(() ->
                new IllegalArgumentException("Effect is no longer registered: " + effect.id()));
        parameters.set(definition.pack(effect));
    }

    private void renderFrame(S snapshot) {
        if (closed) return;
        EffectParameterBlock frameParameters = parameters.get();

        Optional<? extends Lease<P>> effect = backend.tryAcquirePipeline(plan.effect().program());
        if (effect.isEmpty()) return;

        try (Lease<P> effectLease = effect.orElseThrow()) {
            Optional<? extends Lease<P>> composite = backend.tryAcquirePipeline(plan.compositeProgram());
            if (composite.isEmpty()) return;

            try (Lease<P> compositeLease = composite.orElseThrow();
                 A sampler = backend.createSampler()) {
                backend.renderEffect(snapshot, effectLease, sampler, frameParameters);
                backend.composite(snapshot, compositeLease, sampler);
            }
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException("Fullscreen effect frame execution failed", failure);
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
            listenerRegistration.close();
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
                "Failed to release fullscreen effect registrations", failure);
    }

    private static void closeAfterFailure(AutoCloseable resource, Throwable original) {
        if (resource == null) return;
        try {
            resource.close();
        } catch (Exception | Error cleanupFailure) {
            original.addSuppressed(cleanupFailure);
        }
    }

    public interface Backend<S, P, A extends AutoCloseable> {
        void registerProgram(ShaderResourceId id, RenderPassProfile profile, boolean parameterized);
        default AutoCloseable acquireProgram(
                ShaderResourceId id, RenderPassProfile profile, boolean parameterized) {
            registerProgram(id, profile, parameterized);
            return () -> {};
        }
        Optional<? extends Lease<P>> tryAcquirePipeline(ShaderResourceId id);
        A createSampler();
        void renderEffect(S snapshot, Lease<P> pipeline, A sampler, EffectParameterBlock parameters);
        void composite(S snapshot, Lease<P> pipeline, A sampler);
        AutoCloseable registerFrameListener(Consumer<S> listener);
    }

    public interface Lease<P> extends AutoCloseable {
        P value();
        @Override void close();
    }
}
