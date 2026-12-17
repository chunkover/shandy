package dev.chunkover.shandy.neoforge.mixin;

import dev.chunkover.shandy.runtime.VulkanStorageBufferUsage;
import org.lwjgl.vulkan.VK10;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Adds Vulkan storage-buffer usage only for buffers explicitly marked by Shandy.
 * Unknown RenderPearl usage bits remain untouched for every other caller.
 */
@Mixin(targets = "com.mojang.renderpearl.backend.vulkan.VulkanConst")
public abstract class VulkanStorageBufferUsageMixin {
    @Inject(method = "bufferUsageToVk(I)I", at = @At("RETURN"), cancellable = true)
    private static void shandy$addStorageBufferUsage(int usage, CallbackInfoReturnable<Integer> cir) {
        if (VulkanStorageBufferUsage.requested(usage)) {
            cir.setReturnValue(cir.getReturnValue() | VK10.VK_BUFFER_USAGE_STORAGE_BUFFER_BIT);
        }
    }
}
