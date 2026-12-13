package dev.chunkover.shandy.api;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PostProcessingTest {
    @Test
    void rejectsAnEmptyEffectList() {
        IllegalStateException failure = assertThrows(
                IllegalStateException.class,
                () -> PostProcessing.create().enable());
        assertTrue(failure.getMessage().contains("at least one effect"));
    }

    @Test
    void rejectsEffectChainsUntilPingPongTargetsExist() {
        UnsupportedOperationException failure = assertThrows(
                UnsupportedOperationException.class,
                () -> PostProcessing.create()
                        .add(Effects.grayscale())
                        .add(Effects.vignette(0.4))
                        .enable());
        assertTrue(failure.getMessage().contains("ping-pong"));
    }

    @Test
    void rejectsEffectsWithoutBundledShaderPrograms() {
        UnsupportedOperationException failure = assertThrows(
                UnsupportedOperationException.class,
                () -> PostProcessing.create().add(Effects.blur(2.0)).enable());
        assertTrue(failure.getMessage().contains("shandy:blur"));
    }

    @Test
    void reportsMissingLoaderBackendAfterResolvingThePlan() {
        IllegalStateException failure = assertThrows(
                IllegalStateException.class,
                () -> PostProcessing.create().add(Effects.grayscale()).enable());
        assertTrue(failure.getMessage().contains("No Shandy loader backend"));
    }
}
