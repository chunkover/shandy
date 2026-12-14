package examplemod;

import dev.chunkover.shandy.Shandy;
import dev.chunkover.shandy.api.EffectRegistry;
import dev.chunkover.shandy.api.PostProcessing;
import dev.chunkover.shandy.api.RenderEffect;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforge.client.event.lifecycle.ClientStoppingEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.Map;

/**
 * Runnable NeoForge consumer-mod entrypoint for the Shandy community effect SPI.
 *
 * <p>GPU-backed post-processing is installed from the first after-level render
 * event, after Minecraft has created its rendering device and entered the
 * render loop. FML client setup is intentionally limited to CPU-side registry
 * work.</p>
 */
@Mod("shandy_community_effect_example")
public final class ExampleMod {
    private PostProcessing.Session session;
    private EffectRegistry.RegistrationGroup effectRegistrations;

    public ExampleMod(IEventBus modEventBus) {
        if (FMLLoader.getCurrent().getDist() == Dist.CLIENT) {
            modEventBus.addListener(this::onClientSetup);
            NeoForge.EVENT_BUS.addListener(this::onAfterLevel);
            NeoForge.EVENT_BUS.addListener(this::onClientStopping);
        }
    }

    private void onClientSetup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
        event.enqueueWork(() -> effectRegistrations = Shandy.registerEffects(new ExampleEffects()));
    }

    private void onAfterLevel(RenderLevelStageEvent.AfterLevel event) {
        if (session != null || effectRegistrations == null) {
            return;
        }
        session = Shandy.postProcessing()
                .add(new RenderEffect("examplemod:contrast", Map.of("amount", 0.35)))
                .enable();
    }

    private void onClientStopping(ClientStoppingEvent event) {
        if (session != null) {
            session.close();
            session = null;
        }
        if (effectRegistrations != null) {
            effectRegistrations.close();
            effectRegistrations = null;
        }
    }
}
