package dev.chunkover.shandy.neoforge;

import dev.chunkover.shandy.Shandy;
import net.neoforged.fml.common.Mod;

/**
 * NeoForge entrypoint.
 */
@Mod(Shandy.MOD_ID)
public final class ShandyNeoForge {
    public ShandyNeoForge() {
        NeoForgeRenderTargetEvents.install();
        Shandy.LOGGER.log(System.Logger.Level.INFO, "Shandy initialized on NeoForge");
    }
}
