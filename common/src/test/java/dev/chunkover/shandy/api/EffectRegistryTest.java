package dev.chunkover.shandy.api;

import dev.chunkover.shandy.Shandy;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class EffectRegistryTest {
    @Test
    void defaultRegistryContainsBuiltInExecutableEffects() {
        EffectRegistry registry = EffectRegistry.createDefault();

        assertEquals(4, registry.size());
        assertTrue(registry.find("shandy:grayscale").isPresent());
        assertTrue(registry.find("shandy:vignette").isPresent());
    }

    @Test
    void rejectsDuplicateAndReservedEffectIds() {
        EffectRegistry registry = new EffectRegistry();
        EffectDefinition definition = definition("examplemod:custom");

        registry.register(definition);
        assertThrows(IllegalArgumentException.class, () -> registry.register(definition));
        assertThrows(IllegalArgumentException.class, () -> registry.register(
                definition("shandy:custom")));
    }

    @Test
    void registrationHandleRemovesOnlyItsOwnDefinition() {
        EffectRegistry registry = new EffectRegistry();
        EffectRegistry.Registration registration = registry.register(definition("examplemod:custom"));

        assertTrue(registry.find("examplemod:custom").isPresent());
        registration.close();
        registration.close();

        assertTrue(registry.find("examplemod:custom").isEmpty());
    }

    @Test
    void resolvesCommunityEffectThroughShandyProviderAndPacksParameters() {
        AtomicReference<EffectRegistry.Registration> registration = new AtomicReference<>();
        Shandy.registerEffects(registry -> registration.set(registry.register(
                new EffectDefinition(
                        "testprovider:parameterized",
                        new ShaderResourceId("testprovider", "post/parameterized"),
                        new EffectParameterSchema(List.of(
                                new EffectParameterSchema.Field("amount", 0.0, 1.0)
                        ))
                )
        )));

        try {
            RenderPipeline pipeline = RenderPipelines.create()
                    .source(RenderSource.WORLD)
                    .effect(new RenderEffect("testprovider:parameterized", Map.of("amount", 0.375)))
                    .output(RenderTarget.SCREEN)
                    .build();

            EffectPlan.ResolvedEffect resolved = EffectPlans.resolve(pipeline)
                    .plan().orElseThrow().effects().getFirst();

            assertEquals(new ShaderResourceId("testprovider", "post/parameterized"), resolved.program());
            assertEquals(1, resolved.parameters().parameterCount());
            assertEquals(0.375f, resolved.parameters().data().getFloat(0));
        } finally {
            registration.get().close();
        }
    }

    private static EffectDefinition definition(String id) {
        return EffectDefinition.fullscreen(
                id,
                new ShaderResourceId("examplemod", "post/custom"),
                EffectParameterSchema.empty()
        );
    }
}
