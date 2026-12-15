package dev.chunkover.shandy.api;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FullscreenEffectChainPlanTest {
    @Test
    void resolvesOrderedPassesAcrossAlternatingBuffers() {
        RenderPipeline pipeline = RenderPipelines.create()
                .source(RenderSource.WORLD)
                .effect(Effects.grayscale())
                .effect(Effects.grayscale())
                .effect(Effects.grayscale())
                .effect(Effects.grayscale())
                .output(RenderTarget.SCREEN)
                .build();

        FullscreenEffectChainPlan plan = FullscreenEffectPlans.resolveChain(
                EffectPlans.resolve(pipeline).plan().orElseThrow()
        ).orElseThrow();

        assertEquals(List.of(
                new FullscreenEffectChainPlan.Pass(
                        new EffectPlan.ResolvedEffect(
                                Effects.grayscale(),
                                new ShaderResourceId("shandy", "examples/post/grayscale")),
                        FullscreenEffectChainPlan.Input.SCENE,
                        FullscreenEffectChainPlan.Buffer.A),
                new FullscreenEffectChainPlan.Pass(
                        new EffectPlan.ResolvedEffect(
                                Effects.grayscale(),
                                new ShaderResourceId("shandy", "examples/post/grayscale")),
                        FullscreenEffectChainPlan.Input.BUFFER_A,
                        FullscreenEffectChainPlan.Buffer.B),
                new FullscreenEffectChainPlan.Pass(
                        new EffectPlan.ResolvedEffect(
                                Effects.grayscale(),
                                new ShaderResourceId("shandy", "examples/post/grayscale")),
                        FullscreenEffectChainPlan.Input.BUFFER_B,
                        FullscreenEffectChainPlan.Buffer.A),
                new FullscreenEffectChainPlan.Pass(
                        new EffectPlan.ResolvedEffect(
                                Effects.grayscale(),
                                new ShaderResourceId("shandy", "examples/post/grayscale")),
                        FullscreenEffectChainPlan.Input.BUFFER_A,
                        FullscreenEffectChainPlan.Buffer.B)
        ), plan.passes());
        assertEquals(FullscreenEffectChainPlan.Buffer.B, plan.finalBuffer());
        assertEquals(
                new ShaderResourceId("shandy", "examples/post/copy"),
                plan.compositeProgram());
    }

    @Test
    void expandsGaussianBlurIntoHorizontalAndVerticalPasses() {
        RenderPipeline pipeline = RenderPipelines.create()
                .source(RenderSource.WORLD)
                .effect(Effects.blur(6.0))
                .output(RenderTarget.SCREEN)
                .build();

        EffectPlan resolved = EffectPlans.resolve(pipeline).plan().orElseThrow();
        FullscreenEffectChainPlan chain = FullscreenEffectPlans.resolveChain(resolved).orElseThrow();

        assertEquals(2, chain.passes().size());
        assertEquals(FullscreenEffectChainPlan.Input.SCENE, chain.passes().get(0).input());
        assertEquals(FullscreenEffectChainPlan.Buffer.A, chain.passes().get(0).output());
        assertEquals(FullscreenEffectChainPlan.Input.BUFFER_A, chain.passes().get(1).input());
        assertEquals(FullscreenEffectChainPlan.Buffer.B, chain.passes().get(1).output());
        assertEquals(6.0f, chain.passes().get(0).effect().parameters().data().getFloat(0));
        assertEquals(0.0f, chain.passes().get(0).effect().parameters().data().getFloat(16));
        assertEquals(6.0f, chain.passes().get(1).effect().parameters().data().getFloat(0));
        assertEquals(1.0f, chain.passes().get(1).effect().parameters().data().getFloat(16));
        assertEquals(FullscreenEffectChainPlan.Buffer.B, chain.finalBuffer());
    }

    @Test
    void rejectsAPlanWhosePassReadsAndWritesTheSameBuffer() {
        EffectPlan.ResolvedEffect effect = new EffectPlan.ResolvedEffect(
                Effects.grayscale(),
                new ShaderResourceId("shandy", "examples/post/grayscale"));

        assertThrows(IllegalArgumentException.class, () ->
                new FullscreenEffectChainPlan.Pass(
                        effect,
                        FullscreenEffectChainPlan.Input.BUFFER_A,
                        FullscreenEffectChainPlan.Buffer.A));
    }

    @Test
    void rejectsBrokenPassDependenciesAndWrongFinalBuffer() {
        EffectPlan.ResolvedEffect effect = new EffectPlan.ResolvedEffect(
                Effects.grayscale(),
                new ShaderResourceId("shandy", "examples/post/grayscale"));

        assertThrows(IllegalArgumentException.class, () ->
                new FullscreenEffectChainPlan(
                        RenderSource.WORLD,
                        List.of(new FullscreenEffectChainPlan.Pass(
                                effect,
                                FullscreenEffectChainPlan.Input.BUFFER_B,
                                FullscreenEffectChainPlan.Buffer.A)),
                        BuiltinEffectCatalog.fullscreenCompositeProgram(),
                        RenderTarget.SCREEN,
                        FullscreenEffectChainPlan.Buffer.A));

        assertThrows(IllegalArgumentException.class, () ->
                new FullscreenEffectChainPlan(
                        RenderSource.WORLD,
                        List.of(new FullscreenEffectChainPlan.Pass(
                                effect,
                                FullscreenEffectChainPlan.Input.SCENE,
                                FullscreenEffectChainPlan.Buffer.A)),
                        BuiltinEffectCatalog.fullscreenCompositeProgram(),
                        RenderTarget.SCREEN,
                        FullscreenEffectChainPlan.Buffer.B));
    }
}
