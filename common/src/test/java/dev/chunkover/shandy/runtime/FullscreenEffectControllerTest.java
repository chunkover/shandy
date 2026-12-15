package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.EffectPlans;
import dev.chunkover.shandy.api.Effects;
import dev.chunkover.shandy.api.EffectParameterBlock;
import dev.chunkover.shandy.api.FullscreenEffectPlan;
import dev.chunkover.shandy.api.FullscreenEffectPlans;
import dev.chunkover.shandy.api.RenderPassProfile;
import dev.chunkover.shandy.api.RenderPipeline;
import dev.chunkover.shandy.api.RenderPipelines;
import dev.chunkover.shandy.api.RenderSource;
import dev.chunkover.shandy.api.RenderTarget;
import dev.chunkover.shandy.api.RenderEffect;
import dev.chunkover.shandy.api.ShaderResourceId;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FullscreenEffectControllerTest {
    @Test
    void registersProgramsAndExecutesBothPassesForEachFrame() {
        FakeBackend backend = new FakeBackend();
        FullscreenEffectController<String, String, FakeSampler> controller =
                FullscreenEffectController.install(backend, grayscalePlan());

        assertEquals(List.of(
                "register:shandy:examples/post/grayscale:FULLSCREEN_COLOR",
                "register:shandy:examples/post/copy:COLOR_ONLY"
        ), backend.events);

        backend.emit("frame-1");

        assertTrue(backend.events.contains("effect:frame-1"));
        assertTrue(backend.events.contains("composite:frame-1"));
        assertEquals(2, backend.closedLeases);
        assertEquals(1, backend.closedSamplers);

        controller.close();
        assertEquals(1, backend.listenerRemovals);
        backend.emit("frame-2");
        assertFalse(backend.events.contains("effect:frame-2"));
    }

    @Test
    void rollsBackProgramRegistrationsWhenListenerInstallationFails() {
        FakeBackend backend = new FakeBackend();
        backend.failListenerRegistration = true;

        assertThrows(IllegalStateException.class,
                () -> FullscreenEffectController.install(backend, grayscalePlan()));

        assertEquals(2, backend.programRegistrationAcquisitions);
        assertEquals(2, backend.programRegistrationReleases);
    }

    @Test
    void skipsFrameAndReleasesAvailableLeaseWhenPipelineIsNotReady() {
        FakeBackend backend = new FakeBackend();
        backend.compositeReady = false;
        FullscreenEffectController<String, String, FakeSampler> controller =
                FullscreenEffectController.install(backend, grayscalePlan());

        backend.emit("frame");

        assertFalse(backend.events.contains("effect:frame"));
        assertEquals(1, backend.closedLeases);
        assertEquals(0, backend.closedSamplers);
        controller.close();
    }

    @Test
    void releasesEffectLeaseWhenCompositePipelineAcquisitionThrows() {
        FakeBackend backend = new FakeBackend();
        backend.failCompositeAcquisition = true;
        FullscreenEffectController<String, String, FakeSampler> controller =
                FullscreenEffectController.install(backend, grayscalePlan());

        assertThrows(IllegalStateException.class, () -> backend.emit("frame"));

        assertEquals(1, backend.closedLeases);
        assertEquals(0, backend.closedSamplers);
        controller.close();
    }

    @Test
    void retriesCloseAfterListenerRemovalFails() {
        FakeBackend backend = new FakeBackend();
        backend.failListenerRemovalOnce = true;
        FullscreenEffectController<String, String, FakeSampler> controller =
                FullscreenEffectController.install(backend, grayscalePlan());

        assertThrows(IllegalStateException.class, controller::close);
        controller.close();
        backend.emit("after-close");

        assertEquals(2, backend.listenerRemovalAttempts);
        assertFalse(backend.events.contains("effect:after-close"));
    }

    @Test
    void closeIsIdempotent() {
        FakeBackend backend = new FakeBackend();
        FullscreenEffectController<String, String, FakeSampler> controller =
                FullscreenEffectController.install(backend, grayscalePlan());

        controller.close();
        controller.close();

        assertEquals(1, backend.listenerRemovals);
    }

    @Test
    void releasesProgramRegistrationsAfterListenerIsRemoved() {
        FakeBackend backend = new FakeBackend();
        FullscreenEffectController<String, String, FakeSampler> controller =
                FullscreenEffectController.install(backend, grayscalePlan());

        assertEquals(2, backend.programRegistrationAcquisitions);
        assertEquals(0, backend.programRegistrationReleases);
        controller.close();
        assertEquals(2, backend.programRegistrationReleases);
        controller.close();
        assertEquals(2, backend.programRegistrationReleases);
    }

    @Test
    void updatesSingleEffectParametersWithoutReRegisteringPrograms() {
        FakeBackend backend = new FakeBackend();
        FullscreenEffectController<String, String, FakeSampler> controller =
                FullscreenEffectController.install(backend, vignettePlan());

        controller.updateParameters(List.of(Effects.vignette(0.9)));
        backend.emit("updated");

        assertEquals(0.9f, backend.lastParameter, 0.0001f);
        assertEquals(2, backend.events.stream().filter(event -> event.startsWith("register:")).count());
        controller.close();
    }

    @Test
    void rejectsInvalidSingleEffectUpdateWithoutReplacingCurrentParameters() {
        FakeBackend backend = new FakeBackend();
        FullscreenEffectController<String, String, FakeSampler> controller =
                FullscreenEffectController.install(backend, vignettePlan());

        assertThrows(IllegalArgumentException.class,
                () -> controller.updateParameters(List.of(Effects.grayscale())));
        assertThrows(IllegalArgumentException.class,
                () -> controller.updateParameters(List.of(
                        new RenderEffect("shandy:vignette", java.util.Map.of("strength", 1.5)))));

        backend.emit("unchanged");
        assertEquals(0.2f, backend.lastParameter, 0.0001f);
        controller.close();
    }

    private static FullscreenEffectPlan grayscalePlan() {
        RenderPipeline pipeline = RenderPipelines.create()
                .source(RenderSource.WORLD)
                .effect(Effects.grayscale())
                .output(RenderTarget.SCREEN)
                .build();
        return FullscreenEffectPlans.resolve(
                EffectPlans.resolve(pipeline).plan().orElseThrow()
        ).orElseThrow();
    }

    private static FullscreenEffectPlan vignettePlan() {
        RenderPipeline pipeline = RenderPipelines.create()
                .source(RenderSource.WORLD)
                .effect(Effects.vignette(0.2))
                .output(RenderTarget.SCREEN)
                .build();
        return FullscreenEffectPlans.resolve(
                EffectPlans.resolve(pipeline).plan().orElseThrow()
        ).orElseThrow();
    }

    private static final class FakeBackend
            implements FullscreenEffectController.Backend<String, String, FakeSampler> {
        private final List<String> events = new ArrayList<>();
        private Consumer<String> listener;
        private boolean compositeReady = true;
        private boolean failCompositeAcquisition;
        private int closedLeases;
        private int closedSamplers;
        private int listenerRemovals;
        private int programRegistrationAcquisitions;
        private int programRegistrationReleases;
        private int listenerRemovalAttempts;
        private boolean failListenerRemovalOnce;
        private boolean failListenerRegistration;
        private float lastParameter = Float.NaN;

        @Override
        public void registerProgram(ShaderResourceId id, RenderPassProfile profile, boolean parameterized) {
            events.add("register:" + id + ":" + profile);
        }

        @Override
        public AutoCloseable acquireProgram(ShaderResourceId id, RenderPassProfile profile, boolean parameterized) {
            registerProgram(id, profile, parameterized);
            programRegistrationAcquisitions++;
            return () -> programRegistrationReleases++;
        }

        @Override
        public Optional<? extends FullscreenEffectController.Lease<String>> tryAcquirePipeline(
                ShaderResourceId id
        ) {
            if (id.path().endsWith("/copy") && failCompositeAcquisition) {
                throw new IllegalStateException("synthetic pipeline acquisition failure");
            }
            if (id.path().endsWith("/copy") && !compositeReady) {
                return Optional.empty();
            }
            return Optional.of(new FakeLease(this, id.toString()));
        }

        @Override
        public FakeSampler createSampler() {
            return new FakeSampler(this);
        }

        @Override
        public void renderEffect(String snapshot, FullscreenEffectController.Lease<String> pipeline, FakeSampler sampler, EffectParameterBlock parameters) {
            events.add("effect:" + snapshot);
            if (parameters.parameterCount() > 0) lastParameter = parameters.data().getFloat(0);
        }

        @Override
        public void composite(String snapshot, FullscreenEffectController.Lease<String> pipeline, FakeSampler sampler) {
            events.add("composite:" + snapshot);
        }

        @Override
        public AutoCloseable registerFrameListener(Consumer<String> listener) {
            if (failListenerRegistration) {
                throw new IllegalStateException("synthetic listener registration failure");
            }
            this.listener = listener;
            return () -> {
                listenerRemovalAttempts++;
                if (failListenerRemovalOnce) {
                    failListenerRemovalOnce = false;
                    throw new IllegalStateException("synthetic listener removal failure");
                }
                listenerRemovals++;
                this.listener = null;
            };
        }

        private void emit(String snapshot) {
            if (listener != null) {
                listener.accept(snapshot);
            }
        }
    }

    private static final class FakeLease implements FullscreenEffectController.Lease<String> {
        private final FakeBackend backend;
        private final String value;
        private boolean closed;

        private FakeLease(FakeBackend backend, String value) {
            this.backend = backend;
            this.value = value;
        }

        @Override
        public String value() {
            return value;
        }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                backend.closedLeases++;
            }
        }
    }

    private static final class FakeSampler implements AutoCloseable {
        private final FakeBackend backend;
        private boolean closed;

        private FakeSampler(FakeBackend backend) {
            this.backend = backend;
        }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                backend.closedSamplers++;
            }
        }
    }
}
