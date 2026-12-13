package examplemod;

import dev.chunkover.shandy.Shandy;
import dev.chunkover.shandy.api.EffectDefinition;
import dev.chunkover.shandy.api.EffectParameterSchema;
import dev.chunkover.shandy.api.EffectRegistry;
import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShandyEffectProvider;

import java.util.List;

/** Example third-party effect provider for NeoForge. */
public final class ExampleEffects implements ShandyEffectProvider {
    private static EffectRegistry.Registration registration;

    private ExampleEffects() {
    }

    public static synchronized void register() {
        if (registration != null) {
            return;
        }
        Shandy.registerEffects(new ExampleEffects());
    }

    @Override
    public void register(EffectRegistry registry) {
        registration = registry.register(EffectDefinition.fullscreen(
                "examplemod:contrast",
                new ShaderResourceId("examplemod", "post/contrast"),
                new EffectParameterSchema(List.of(
                        new EffectParameterSchema.Field("amount", 0.0, 1.0)
                ))
        ));
    }

    public static synchronized void unregister() {
        if (registration != null) {
            registration.close();
            registration = null;
        }
    }
}
