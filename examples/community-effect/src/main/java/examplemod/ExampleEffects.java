package examplemod;

import dev.chunkover.shandy.Shandy;
import dev.chunkover.shandy.api.EffectDefinition;
import dev.chunkover.shandy.api.EffectParameterSchema;
import dev.chunkover.shandy.api.EffectRegistry;
import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShandyEffectProvider;

/**
 * Example third-party effect provider.
 *
 * <p>Call {@link #register()} from the mod's client initializer.</p>
 */
public final class ExampleEffects implements ShandyEffectProvider {
    private static EffectRegistry.Registration registration;

    private ExampleEffects() {
    }

    public static synchronized void register() {
        if (registration != null) {
            return;
        }
        ExampleEffects provider = new ExampleEffects();
        Shandy.registerEffects(provider);
    }

    @Override
    public void register(EffectRegistry registry) {
        registration = registry.register(EffectDefinition.fullscreen(
                "examplemod:contrast",
                new ShaderResourceId("examplemod", "post/contrast"),
                new EffectParameterSchema(java.util.List.of(
                        new EffectParameterSchema.Field("amount", 0.0, 1.0)
                ))
        ));
    }

    /** Call during client teardown if the host loader exposes a suitable hook. */
    public static synchronized void unregister() {
        if (registration != null) {
            registration.close();
            registration = null;
        }
    }
}
