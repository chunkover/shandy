package dev.chunkover.shandy.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EffectPlansTest {
    @Test
    void resolvesSupportedEffectsInDeclaredOrder() {
        RenderPipeline pipeline = RenderPipelines.create()
                .source(RenderSource.WORLD)
                .effect(Effects.grayscale())
                .output(RenderTarget.SCREEN)
                .build();

        EffectResolution result = EffectPlans.resolve(pipeline);

        assertTrue(result.successful());
        EffectPlan plan = result.plan().orElseThrow();
        assertEquals(RenderSource.WORLD, plan.source());
        assertEquals(RenderTarget.SCREEN, plan.target());
        assertEquals(1, plan.effects().size());
        assertEquals("shandy:grayscale", plan.effects().getFirst().effect().id());
        assertEquals(
                new ShaderResourceId("shandy", "examples/post/grayscale"),
                plan.effects().getFirst().program()
        );
        assertTrue(plan.effects().getFirst().parameters().isEmpty());
    }

    @Test
    void resolvesVignetteAndPreservesItsPackedParameter() {
        RenderPipeline pipeline = RenderPipelines.create().source(RenderSource.WORLD)
                .effect(Effects.vignette(0.65)).output(RenderTarget.SCREEN).build();

        EffectPlan plan = EffectPlans.resolve(pipeline).plan().orElseThrow();
        EffectPlan.ResolvedEffect vignette = plan.effects().getFirst();

        assertEquals(new ShaderResourceId("shandy", "examples/post/vignette"), vignette.program());
        assertEquals(1, vignette.parameters().parameterCount());
        assertEquals(16, vignette.parameters().byteSize());
        assertEquals(0.65f, vignette.parameters().data().getFloat(0), 0.00001f);
    }

    @Test
    void resolvesSaturationAndPreservesItsPackedParameter() {
        RenderPipeline pipeline = RenderPipelines.create().source(RenderSource.WORLD)
                .effect(Effects.saturation(1.35)).output(RenderTarget.SCREEN).build();

        EffectPlan plan = EffectPlans.resolve(pipeline).plan().orElseThrow();
        EffectPlan.ResolvedEffect saturation = plan.effects().getFirst();

        assertEquals(new ShaderResourceId("shandy", "examples/post/saturation"), saturation.program());
        assertEquals(1, saturation.parameters().parameterCount());
        assertEquals(16, saturation.parameters().byteSize());
        assertEquals(1.35f, saturation.parameters().data().getFloat(0), 0.00001f);
    }

    @Test
    void resolvesInvertAndSepiaInDeclaredOrder() {
        RenderPipeline pipeline = RenderPipelines.create().source(RenderSource.WORLD)
                .effect(Effects.invert()).effect(Effects.sepia()).output(RenderTarget.SCREEN).build();
        EffectResolution result = EffectPlans.resolve(pipeline);
        assertTrue(result.successful());
        assertEquals(java.util.List.of(
                new ShaderResourceId("shandy", "examples/post/invert"),
                new ShaderResourceId("shandy", "examples/post/sepia")),
                result.plan().orElseThrow().effects().stream().map(EffectPlan.ResolvedEffect::program).toList());
    }

    @Test
    void rejectsEntirePipelineWhenAnEffectIsUnsupported() {
        RenderPipeline pipeline = RenderPipelines.create()
                .source(RenderSource.WORLD)
                .effect(Effects.grayscale())
                .effect(Effects.blur(3.0))
                .effect(Effects.bloom(0.5))
                .output(RenderTarget.SCREEN)
                .build();

        EffectResolution result = EffectPlans.resolve(pipeline);

        assertFalse(result.successful());
        assertTrue(result.plan().isEmpty());
        assertEquals(
                java.util.List.of("shandy:blur", "shandy:bloom"),
                result.unsupportedEffectIds()
        );
    }

    @Test
    void resolvesEmptyEffectPipeline() {
        RenderPipeline pipeline = RenderPipelines.create()
                .source(RenderSource.WORLD)
                .output(RenderTarget.SCREEN)
                .build();

        assertTrue(EffectPlans.resolve(pipeline).successful());
        assertTrue(EffectPlans.resolve(pipeline).plan().orElseThrow().effects().isEmpty());
    }
}
