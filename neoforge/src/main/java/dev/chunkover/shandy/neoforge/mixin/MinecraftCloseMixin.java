package dev.chunkover.shandy.neoforge.mixin;

import dev.chunkover.shandy.neoforge.NeoForgeRenderTargetEvents;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Moves GPU-owned cleanup to Minecraft's final client-resource teardown phase.
 * ClientStoppingEvent fires before Minecraft frees its renderer resources.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftCloseMixin {
    @Inject(method = "close", at = @At("HEAD"))
    private void shandy$closeClientResources(CallbackInfo callbackInfo) {
        NeoForgeRenderTargetEvents.onClientResourcesClosing();
    }
}
