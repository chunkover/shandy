package examplemod;

import dev.chunkover.shandy.Shandy;
import dev.chunkover.shandy.api.PostProcessing;
import dev.chunkover.shandy.api.RenderEffect;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.client.event.ClientStoppingEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.Map;

/**
 * Runnable NeoForge consumer-mod entrypoint for the Shandy community effect SPI.
 */
@Mod("shandy_community_effect_example")
public final class ExampleMod {
    private PostProcessing.Session session;

    public ExampleMod(IEventBus modEventBus, ModContainer modContainer) {
        if (FMLEnvironment.dist == Dist.CLIENT) {
            modEventBus.addListener(this::onClientSetup);
            NeoForge.EVENT_BUS.addListener(this::onClientStopping);
        }
    }

    private void onClientSetup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            ExampleEffects.register();
            session = Shandy.postProcessing()
                    .add(new RenderEffect("examplemod:contrast", Map.of("amount", 0.35)))
                    .enable();
        });
    }

    private void onClientStopping(ClientStoppingEvent event) {
        Minecraft.getInstance().execute(() -> {
            if (session != null) {
                session.close();
                session = null;
            }
            ExampleEffects.unregister();
        });
    }
}
