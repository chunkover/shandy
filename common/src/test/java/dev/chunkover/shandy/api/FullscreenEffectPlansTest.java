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
    void singleEffectAdapterRejectsMultiEffectPlan() {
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
    void resolvesOrderedInvertAndSepiaChainWithPingPongTargets() {
        RenderPipeline pipeline = RenderPipelines.create()
                .source(RenderSource.WORLD)
                .effect(Effects.invert())
                .effect(Effects.sepia())
                .output(RenderTarget.SCREEN)
                .build();

        FullscreenEffectChainPlan chain = FullscreenEffectPlans.resolveChain(
                EffectPlans.resolve(pipeline).plan().orElseThrow()
        ).orElseThrow();

        assertEquals(2, chain.passes().size());
        assertEquals("shandy:invert", chain.passes().get(0).effect().effect().id());
        assertEquals(FullscreenEffectChainPlan.Input.SCENE, chain.passes().get(0).input());
        assertEquals(FullscreenEffectChainPlan.Buffer.A, chain.passes().get(0).output());
        assertEquals("shandy:sepia", chain.passes().get(1).effect().effect().id());
        assertEquals(FullscreenEffectChainPlan.Input.BUFFER_A, chain.passes().get(1).input());
        assertEquals(FullscreenEffectChainPlan.Buffer.B, chain.passes().get(1).output());
        assertEquals(FullscreenEffectChainPlan.Buffer.B, chain.finalBuffer());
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
