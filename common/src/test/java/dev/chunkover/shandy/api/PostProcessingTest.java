package dev.chunkover.shandy.api;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PostProcessingTest {
    @Test void retriesSessionCloseAfterDelegateFailure() {
        java.util.concurrent.atomic.AtomicInteger attempts = new java.util.concurrent.atomic.AtomicInteger();
        PostProcessing.Session session = new PostProcessing.Session(() -> {
            if (attempts.incrementAndGet() == 1) {
                throw new IllegalStateException("transient close failure");
            }
        });

        assertThrows(IllegalStateException.class, session::close);
        session.close();
        session.close();
        org.junit.jupiter.api.Assertions.assertEquals(2, attempts.get());
    }

    @Test void rejectsAnEmptyEffectList() {
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> PostProcessing.create().enable());
        assertTrue(failure.getMessage().contains("at least one effect"));
    }

    @Test void rejectsChainsContainingEffectsWithoutBundledPrograms() {
        UnsupportedOperationException failure = assertThrows(UnsupportedOperationException.class,
                () -> PostProcessing.create().add(Effects.grayscale())
                        .add(Effects.bloom(0.5)).enable());
        assertTrue(failure.getMessage().contains("shandy:bloom"));
    }

    @Test void reportsMissingLoaderChainBackendAfterResolvingThePlan() {
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> PostProcessing.create().add(Effects.grayscale())
                        .add(Effects.grayscale()).enable());
        assertTrue(failure.getMessage().contains("No Shandy loader chain backend"));
    }

    @Test void routesSingleMultiPassBlurThroughTheChainBackend() {
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> PostProcessing.create().add(Effects.blur(2.0)).enable());
        assertTrue(failure.getMessage().contains("No Shandy loader chain backend"));
    }

    @Test void resolvesVignetteBeforeReportingMissingSingleEffectBackend() {
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> PostProcessing.create().add(Effects.vignette(0.4)).enable());
        assertTrue(failure.getMessage().contains("No Shandy loader backend"));
    }

    @Test void reportsMissingSingleEffectBackendAfterResolvingThePlan() {
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> PostProcessing.create().add(Effects.grayscale()).enable());
        assertTrue(failure.getMessage().contains("No Shandy loader backend"));
    }
}
