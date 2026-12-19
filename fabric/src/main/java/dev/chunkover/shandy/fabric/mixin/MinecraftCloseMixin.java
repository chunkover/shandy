package dev.chunkover.shandy.fabric.mixin;

import dev.chunkover.shandy.fabric.FabricRenderTargetEvents;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Moves GPU-owned cleanup to Minecraft's final client-resource teardown phase.
 * CLIENT_STOPPING fires earlier, before an integrated server has stopped.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftCloseMixin {
    @Inject(method = "close", at = @At("HEAD"))
    private void shandy$closeClientResources(CallbackInfo callbackInfo) {
        FabricRenderTargetEvents.onClientResourcesClosing();
    }
}
