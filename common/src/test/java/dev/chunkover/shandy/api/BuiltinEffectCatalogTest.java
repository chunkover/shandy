package dev.chunkover.shandy.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class BuiltinEffectCatalogTest {
    @Test void resolvesBundledGrayscaleProgram() {
        assertEquals(java.util.Optional.of(new ShaderResourceId("shandy", "examples/post/grayscale")),
                BuiltinEffectCatalog.shaderProgram(Effects.grayscale()));
    }

    @Test void resolvesBundledInvertAndSepiaPrograms() {
        assertEquals(java.util.Optional.of(new ShaderResourceId("shandy", "examples/post/invert")),
                BuiltinEffectCatalog.shaderProgram(Effects.invert()));
        assertEquals(java.util.Optional.of(new ShaderResourceId("shandy", "examples/post/sepia")),
                BuiltinEffectCatalog.shaderProgram(Effects.sepia()));
    }

    @Test void reportsEffectsWithoutBundledProgramsAsUnsupported() {
        assertTrue(BuiltinEffectCatalog.shaderProgram(Effects.blur(4.0)).isEmpty());
        assertTrue(BuiltinEffectCatalog.shaderProgram(Effects.bloom(0.5)).isEmpty());
        assertTrue(BuiltinEffectCatalog.shaderProgram(Effects.vignette(0.4)).isEmpty());
        assertTrue(BuiltinEffectCatalog.shaderProgram(
                new RenderEffect("shandy:grayscale", java.util.Map.of("strength", 1.0))).isEmpty());
        assertTrue(BuiltinEffectCatalog.shaderProgram(
                new RenderEffect("shandy:invert", java.util.Map.of("strength", 1.0))).isEmpty());
    }
}
