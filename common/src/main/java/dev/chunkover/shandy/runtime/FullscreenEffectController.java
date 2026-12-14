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
    private final AtomicReference<EffectParameterBlock> parameters;
    private volatile boolean closed;

    private FullscreenEffectController(Backend<S, P, A> backend, FullscreenEffectPlan plan) {
        this.backend = Objects.requireNonNull(backend, "backend");
        this.plan = Objects.requireNonNull(plan, "plan");
        this.parameters = new AtomicReference<>(plan.effect().parameters());

        backend.registerProgram(plan.effect().program(), RenderPassProfile.FULLSCREEN_COLOR,
                !plan.effect().parameters().isEmpty());
        backend.registerProgram(plan.compositeProgram(), RenderPassProfile.COLOR_ONLY, false);
        this.listenerRegistration = Objects.requireNonNull(
                backend.registerFrameListener(this::renderFrame), "listenerRegistration");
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

    @Override
    public void close() {
        if (closed) return;
        try {
            listenerRegistration.close();
            closed = true;
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException("Failed to unregister fullscreen effect listener", failure);
        }
    }

    public interface Backend<S, P, A extends AutoCloseable> {
        void registerProgram(ShaderResourceId id, RenderPassProfile profile, boolean parameterized);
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
