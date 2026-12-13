package examplemod;

import dev.chunkover.shandy.Shandy;
import dev.chunkover.shandy.api.EffectRegistry;
import dev.chunkover.shandy.api.PostProcessing;
import dev.chunkover.shandy.api.RenderEffect;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;

import java.util.Map;

/**
 * Runnable Fabric consumer-mod entrypoint for the Shandy community effect SPI.
 */
public final class ExampleMod implements ClientModInitializer {
    private PostProcessing.Session session;
    private EffectRegistry.RegistrationGroup effectRegistrations;

    @Override
    public void onInitializeClient() {
        effectRegistrations = Shandy.registerEffects(new ExampleEffects());
        session = Shandy.postProcessing()
                .add(new RenderEffect("examplemod:contrast", Map.of("amount", 0.35)))
                .enable();

        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            if (session != null) {
                session.close();
                session = null;
            }
            if (effectRegistrations != null) {
                effectRegistrations.close();
                effectRegistrations = null;
            }
        });
    }
}
