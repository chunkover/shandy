package dev.chunkover.shandy.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class RenderPipelineTest {
    @Test
    void buildsAnOrderedPipeline() {
        var pipeline = RenderPipelines.create()
                .source(RenderSource.WORLD)
                .effect(Effects.bloom(0.7))
                .effect(Effects.blur(4.0))
                .output(RenderTarget.SCREEN)
                .build();

        assertEquals(RenderSource.WORLD, pipeline.source());
        assertEquals("shandy:bloom", pipeline.effects().get(0).id());
        assertEquals("shandy:blur", pipeline.effects().get(1).id());
        assertEquals(RenderTarget.SCREEN, pipeline.target());
    }

    @Test
    void createsShaderOptionalGrayscaleDescriptor() {
        RenderEffect grayscale = Effects.grayscale();

        assertEquals("shandy:grayscale", grayscale.id());
        assertEquals(java.util.Map.of(), grayscale.parameters());
    }

    @Test
    void requiresSourceAndOutput() {
        assertThrows(IllegalStateException.class,
                () -> RenderPipelines.create().output(RenderTarget.SCREEN).build());
        assertThrows(IllegalStateException.class,
                () -> RenderPipelines.create().source(RenderSource.WORLD).build());
    }

    @Test
    void validatesEffectParameters() {
        assertThrows(IllegalArgumentException.class, () -> Effects.blur(0));
        assertThrows(IllegalArgumentException.class, () -> Effects.bloom(-1));
        assertThrows(IllegalArgumentException.class, () -> Effects.vignette(1.1));
    }
}
