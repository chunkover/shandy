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
        assertEquals(2, backend.samplerCreations);
        assertEquals(1, backend.samplerReleases,
                "the replaced generation releases its sampler after publication");
        backend.listener.accept("replacement");
        backend.listener.accept("replacement-again");
        assertEquals(6, backend.renderedPasses);
        assertEquals(2, backend.samplerCreations,
                "executing additional frames must not allocate another sampler");
        var statistics = controller.statisticsSnapshot();
        assertEquals(2, statistics.framesStarted());
        assertEquals(2, statistics.framesCompleted());
        assertEquals(0, statistics.framesSkippedPipelineUnavailable());
        assertEquals(0, statistics.framesFailed());
        assertEquals(6, statistics.passesExecuted());
        assertEquals(2, statistics.compositesExecuted());
        assertTrue(statistics.totalExecutionNanos() >= statistics.maxExecutionNanos());
        controller.close();
        assertEquals(4, backend.registrationReleases);
        assertEquals(2, backend.samplerReleases);
    }

    @Test
    void recordsPipelineUnavailableFramesWithoutCountingThemAsFailures() {
        Backend backend = new Backend();
        backend.pipelineUnavailable = true;
        var controller = FullscreenEffectChainController.install(backend, plan(2));

        backend.listener.accept("pipeline-pending");

        var statistics = controller.statisticsSnapshot();
        assertEquals(1, statistics.framesStarted());
        assertEquals(0, statistics.framesCompleted());
        assertEquals(1, statistics.framesSkippedPipelineUnavailable());
        assertEquals(0, statistics.framesFailed());
        assertEquals(0, statistics.passesExecuted());
        assertEquals(0, statistics.compositesExecuted());
        controller.close();
        assertEquals(1, backend.samplerReleases);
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
    void samplerCreationFailureRollsBackCandidateRegistrationsAndKeepsOldGeneration() {
        Backend backend = new Backend();
        var controller = FullscreenEffectChainController.install(backend, plan(1));
        backend.failNextSamplerCreation = true;

        assertThrows(IllegalStateException.class, () -> controller.updateEffects(plan(3)));

        assertEquals(1, controller.plan().passes().size());
        assertEquals(2, backend.registrationReleases,
                "all registrations acquired for the failed candidate must be released");
        assertEquals(0, backend.samplerReleases,
                "the still-active generation keeps its sampler");
        backend.listener.accept("old-generation");
        assertEquals(1, backend.renderedPasses);
        controller.close();
        assertEquals(1, backend.samplerReleases);
    }

    @Test
    void inFlightFrameRetainsOldGenerationUntilItCompletes() {
        Backend backend = new Backend();
        var controller = FullscreenEffectChainController.install(backend, plan(1));
        backend.duringFirstPass = () -> {
            controller.updateEffects(plan(2));
            assertEquals(0, backend.registrationReleases,
                    "the executing frame must retain both old program registrations");
            assertEquals(0, backend.samplerReleases,
                    "the executing frame must retain the old generation sampler");
        };

        backend.listener.accept("overlap");

        assertEquals(2, controller.plan().passes().size());
        assertEquals(2, backend.registrationReleases,
                "the old generation is retired after its final frame reference closes");
        assertEquals(1, backend.samplerReleases,
                "the old sampler is retired after its final frame reference closes");
        controller.close();
        assertEquals(4, backend.registrationReleases);
        assertEquals(2, backend.samplerReleases);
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
            Thread frame = new Thread(() -> {
                try { backend.listener.accept("constructor-race"); }
                finally { backend.frameFinished.countDown(); }
            });
            frame.start();
            await(frameEntered);
            throw new IllegalStateException("synthetic listener registration failure");
        };

        assertThrows(IllegalStateException.class,
                () -> FullscreenEffectChainController.install(backend, plan(1)));

        assertEquals(0, backend.registrationReleases,
                "the constructor must not force-close registrations retained by an active frame");
        assertEquals(0, backend.samplerReleases,
                "the generation sampler must remain alive while the frame is active");
        finishFrame.countDown();
        assertTrue(backend.frameFinished.await(5, TimeUnit.SECONDS));
        assertEquals(2, backend.registrationReleases);
        assertEquals(1, backend.samplerReleases);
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
        private int samplerCreations;
        private int samplerReleases;
        private boolean pipelineUnavailable;
        private boolean failNextSamplerCreation;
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
            return pipelineUnavailable ? Optional.empty() : Optional.of(new PipelineLease());
        }

        @Override public Sampler createSampler() {
            samplerCreations++;
            if (failNextSamplerCreation) {
                failNextSamplerCreation = false;
                throw new IllegalStateException("synthetic sampler allocation failure");
            }
            return new Sampler(() -> samplerReleases++);
        }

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
        private final Runnable onClose;
        private Sampler(Runnable onClose) { this.onClose = onClose; }
        @Override public void close() { onClose.run(); }
    }
}
