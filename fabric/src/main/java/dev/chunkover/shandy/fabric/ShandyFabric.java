package dev.chunkover.shandy.fabric;

import dev.chunkover.shandy.Shandy;
import net.fabricmc.api.ModInitializer;

/**
 * Fabric entrypoint.
 */
public final class ShandyFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        FabricRenderTargetEvents.install();
        FabricShaderResources.install();
        FabricShaderRuntimeService.install();
        FabricFullscreenEffects.installAsDefaultBackend();
        dev.chunkover.shandy.api.PostProcessing.installChainBackend(FabricFullscreenEffectChains::install);
        Shandy.LOGGER.log(System.Logger.Level.INFO, "Shandy initialized on Fabric");
    }
}
