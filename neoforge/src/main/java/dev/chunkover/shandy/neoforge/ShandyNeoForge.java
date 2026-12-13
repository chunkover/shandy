package dev.chunkover.shandy.neoforge;

import dev.chunkover.shandy.Shandy;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

/**
 * NeoForge entrypoint.
 */
@Mod(Shandy.MOD_ID)
public final class ShandyNeoForge {
    public ShandyNeoForge(IEventBus modEventBus) {
        modEventBus.addListener(NeoForgeShaderResources::register);
        NeoForgeShaderRuntimeService.install();
        NeoForgeRenderTargetEvents.install();
        NeoForgeFullscreenEffects.installAsDefaultBackend();
        dev.chunkover.shandy.api.PostProcessing.installChainBackend(NeoForgeFullscreenEffectChains::install);
        Shandy.LOGGER.log(System.Logger.Level.INFO, "Shandy initialized on NeoForge");
    }
}
