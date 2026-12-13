package dev.chunkover.shandy.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BuiltinEffectCatalogTest {
    @Test
    void resolvesBundledGrayscaleProgram() {
        assertEquals(
                java.util.Optional.of(new ShaderResourceId("shandy", "examples/post/grayscale")),
                BuiltinEffectCatalog.shaderProgram(Effects.grayscale())
        );
    }

    @Test
    void reportsEffectsWithoutBundledProgramsAsUnsupported() {
        assertTrue(BuiltinEffectCatalog.shaderProgram(Effects.blur(4.0)).isEmpty());
        assertTrue(BuiltinEffectCatalog.shaderProgram(
                new RenderEffect("shandy:grayscale", java.util.Map.of("strength", 1.0))
        ).isEmpty());
    }
}
