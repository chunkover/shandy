package dev.chunkover.shandy.api;

import dev.chunkover.shandy.Shandy;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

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
        try (EffectRegistry.RegistrationGroup registrations = Shandy.registerEffects(registry ->
                registry.register(new EffectDefinition(
                        "testprovider:parameterized",
                        new ShaderResourceId("testprovider", "post/parameterized"),
                        new EffectParameterSchema(List.of(
                                new EffectParameterSchema.Field("amount", 0.0, 1.0)
                        ))
                )))) {
            assertEquals(1, registrations.size());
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
        }
    }

    @Test
    void providerFailureRollsBackEveryRegistrationFromThatInvocation() {
        EffectRegistry registry = new EffectRegistry();
        registry.register(definition("othermod:occupied"));
        IllegalStateException providerFailure = new IllegalStateException("provider initialization failed");

        IllegalStateException thrown = assertThrows(IllegalStateException.class, () ->
                registry.registerProvider(target -> {
                    target.register(definition("examplemod:first"));
                    target.register(definition("othermod:occupied"));
                }));

        assertSame(providerFailure.getClass(), thrown.getClass());
        assertEquals("Effect ID is already registered: othermod:occupied", thrown.getMessage());
        assertTrue(registry.find("examplemod:first").isEmpty());
        assertTrue(registry.find("othermod:occupied").isPresent());
        assertEquals(1, registry.size());
    }

    @Test
    void registrationGroupClosesAllProviderEffectsAndIsIdempotent() {
        EffectRegistry registry = new EffectRegistry();
        EffectRegistry.RegistrationGroup group = registry.registerProvider(target -> {
            target.register(definition("examplemod:first"));
            target.register(definition("examplemod:second"));
        });

        assertEquals(2, group.size());
        assertEquals(2, registry.size());
        group.close();
        group.close();

        assertEquals(0, registry.size());
    }

    @Test
    void nestedProviderRegistrationIsRejectedWithoutLeakingOuterEffects() {
        EffectRegistry registry = new EffectRegistry();

        assertThrows(IllegalStateException.class, () -> registry.registerProvider(outer -> {
            outer.register(definition("examplemod:outer"));
            registry.registerProvider(inner -> inner.register(definition("examplemod:inner")));
        }));

        assertEquals(0, registry.size());
    }

    private static EffectDefinition definition(String id) {
        return EffectDefinition.fullscreen(
                id,
                new ShaderResourceId("examplemod", "post/custom"),
                EffectParameterSchema.empty()
        );
    }
}
