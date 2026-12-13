package dev.chunkover.shandy.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FullscreenEffectPlansTest {
    @Test
    void resolvesSingleWorldEffectWithCompositeProgram() {
        RenderPipeline pipeline = RenderPipelines.create()
                .source(RenderSource.WORLD)
                .effect(Effects.grayscale())
                .output(RenderTarget.SCREEN)
                .build();

        FullscreenEffectPlan plan = FullscreenEffectPlans.resolve(
                EffectPlans.resolve(pipeline).plan().orElseThrow()
        ).orElseThrow();

        assertEquals(RenderSource.WORLD, plan.source());
        assertEquals("shandy:grayscale", plan.effect().effect().id());
        assertEquals(
                new ShaderResourceId("shandy", "examples/post/grayscale"),
                plan.effect().program()
        );
        assertEquals(
                new ShaderResourceId("shandy", "examples/post/copy"),
                plan.compositeProgram()
        );
        assertEquals(RenderTarget.SCREEN, plan.target());
    }

    @Test
    void rejectsMultiEffectPlanUntilPingPongTargetsExist() {
        RenderPipeline pipeline = RenderPipelines.create()
                .source(RenderSource.WORLD)
                .effect(Effects.grayscale())
                .effect(Effects.grayscale())
                .output(RenderTarget.SCREEN)
                .build();

        EffectPlan plan = EffectPlans.resolve(pipeline).plan().orElseThrow();
        assertFalse(FullscreenEffectPlans.resolve(plan).isPresent());
    }

    @Test
    void rejectsNonWorldOrOffscreenTargets() {
        RenderPipeline pipeline = RenderPipelines.create()
                .source(RenderSource.TEXTURE)
                .effect(Effects.grayscale())
                .output(RenderTarget.OFFSCREEN_TEXTURE)
                .build();

        EffectPlan plan = EffectPlans.resolve(pipeline).plan().orElseThrow();
        assertTrue(FullscreenEffectPlans.resolve(plan).isEmpty());
    }
}
