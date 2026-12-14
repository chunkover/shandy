package examplemod;

import dev.chunkover.shandy.Shandy;
import dev.chunkover.shandy.api.EffectRegistry;
import dev.chunkover.shandy.api.Effects;
import dev.chunkover.shandy.api.PostProcessing;
import dev.chunkover.shandy.api.RenderEffect;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;

import java.util.Map;

/**
 * Runnable Fabric consumer-mod entrypoint for the Shandy community effect SPI.
 *
 * <p>The example deliberately combines a parameterized community effect and
 * a built-in effect to exercise ordered multi-pass post-processing.</p>
 */
public final class ExampleMod implements ClientModInitializer {
    private PostProcessing.Session session;
    private EffectRegistry.RegistrationGroup effectRegistrations;

    @Override
    public void onInitializeClient() {
        effectRegistrations = Shandy.registerEffects(new ExampleEffects());

        LevelRenderEvents.AFTER_RENDER_PASS.register(context -> {
            if (session != null) {
                return;
            }
            session = Shandy.postProcessing()
                    .add(new RenderEffect("examplemod:contrast", Map.of("amount", 0.35)))
                    .add(Effects.vignette(0.85))
                    .enable();
        });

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
