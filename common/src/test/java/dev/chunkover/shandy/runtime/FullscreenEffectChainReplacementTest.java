package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import static org.junit.jupiter.api.Assertions.*;

class FullscreenEffectChainReplacementTest {
    @Test
    void publishesReplacementAndRetiresOldRegistrationsAfterPublication() {
        Backend backend = new Backend();
        var controller = FullscreenEffectChainController.install(backend, plan(1));

        controller.updateEffects(plan(3));

        assertEquals(3, controller.plan().passes().size());
        assertEquals(4, backend.registrationAcquisitions);
        assertEquals(2, backend.registrationReleases);
        backend.listener.accept("replacement");
        assertEquals(3, backend.renderedPasses);
        controller.close();
        assertEquals(4, backend.registrationReleases);
    }

    @Test
    void failedRegistrationRollsBackCandidateAndKeepsOldGenerationActive() {
        Backend backend = new Backend();
        var controller = FullscreenEffectChainController.install(backend, plan(1));
        backend.failRegistrationAt = backend.registrationAcquisitions + 2;

        assertThrows(IllegalStateException.class, () -> controller.updateEffects(plan(3)));

        assertEquals(1, controller.plan().passes().size());
        assertEquals(1, backend.registrationReleases);
        backend.listener.accept("old-still-active");
        assertEquals(1, backend.renderedPasses);
        controller.close();
        assertEquals(3, backend.registrationReleases);
    }

    @Test
    void inFlightFrameRetainsOldGenerationUntilItCompletes() {
        Backend backend = new Backend();
        var controller = FullscreenEffectChainController.install(backend, plan(1));
        backend.duringFirstPass = () -> {
            controller.updateEffects(plan(2));
            assertEquals(0, backend.registrationReleases,
                    "the executing frame must retain both old program registrations");
        };

        backend.listener.accept("overlap");

        assertEquals(2, controller.plan().passes().size());
        assertEquals(2, backend.registrationReleases,
                "the old generation is retired after its final frame reference closes");
        controller.close();
        assertEquals(4, backend.registrationReleases);
    }

    @Test
    void failedListenerInstallationRetiresOwnerButWaitsForAlreadyStartedFrame() throws Exception {
        Backend backend = new Backend();
        CountDownLatch frameEntered = new CountDownLatch(1);
        CountDownLatch finishFrame = new CountDownLatch(1);
        backend.duringFirstPass = () -> {
            frameEntered.countDown();
            await(finishFrame);
        };
        backend.duringRegistration = () -> {
            Thread frame = new Thread(() -> {\n                try { backend.listener.accept("constructor-race"); }\n                finally { backend.frameFinished.countDown(); }\n            });
            frame.start();
            await(frameEntered);
            throw new IllegalStateException("synthetic listener registration failure");
        };

        assertThrows(IllegalStateException.class,
                () -> FullscreenEffectChainController.install(backend, plan(1)));

        assertEquals(0, backend.registrationReleases,
                "the constructor must not force-close registrations retained by an active frame");
        finishFrame.countDown();
        assertTrue(backend.frameFinished.await(5, TimeUnit.SECONDS));
        assertEquals(2, backend.registrationReleases);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new AssertionError("Timed out waiting for test synchronization");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while waiting for test synchronization", interrupted);
        }
    }

    private static FullscreenEffectChainPlan plan(int count) {
        var builder = RenderPipelines.create().source(RenderSource.WORLD);
        for (int index = 0; index < count; index++) builder.effect(Effects.grayscale());
        return FullscreenEffectPlans.resolveChain(
                EffectPlans.resolve(builder.output(RenderTarget.SCREEN).build()).plan().orElseThrow()
        ).orElseThrow();
    }

    private static final class Backend implements FullscreenEffectChainController.Backend<String, String, Sampler> {
        private Consumer<String> listener;
        private int registrationAcquisitions;
        private int registrationReleases;
        private int failRegistrationAt = -1;
        private int renderedPasses;
        private Runnable duringFirstPass;
        private Runnable duringRegistration;
        private final CountDownLatch frameFinished = new CountDownLatch(1);

        @Override public void registerProgram(ShaderResourceId id, RenderPassProfile profile, boolean parameterized) {}

        @Override
        public AutoCloseable acquireProgram(ShaderResourceId id, RenderPassProfile profile, boolean parameterized) {
            int acquisition = ++registrationAcquisitions;
            if (acquisition == failRegistrationAt) throw new IllegalStateException("synthetic registration failure");
            return () -> registrationReleases++;
        }

        @Override
        public Optional<? extends FullscreenEffectChainController.Lease<String>> tryAcquirePipeline(ShaderResourceId id) {
            return Optional.of(new PipelineLease());
        }

        @Override public Sampler createSampler() { return new Sampler(); }

        @Override
        public void renderPass(String snapshot, FullscreenEffectChainPlan.Pass pass,
                FullscreenEffectChainController.Lease<String> pipeline, Sampler sampler,
                EffectParameterBlock parameters) {
            renderedPasses++;
            if (duringFirstPass != null) {
                Runnable callback = duringFirstPass;
                duringFirstPass = null;
                callback.run();
            }
        }

        @Override
        public void composite(String snapshot, FullscreenEffectChainPlan.Buffer finalBuffer,
                FullscreenEffectChainController.Lease<String> pipeline, Sampler sampler) {}

        @Override
        public AutoCloseable registerFrameListener(Consumer<String> listener) {
            this.listener = listener;
            if (duringRegistration != null) duringRegistration.run();
            return () -> this.listener = null;
        }
    }

    private static final class PipelineLease implements FullscreenEffectChainController.Lease<String> {
        @Override public String value() { return "pipeline"; }
        @Override public void close() {}
    }

    private static final class Sampler implements AutoCloseable {
        @Override public void close() {}
    }
}
