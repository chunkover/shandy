package dev.chunkover.shandy.neoforge.mixin;

import com.mojang.renderpearl.api.GpuFormat;
import dev.chunkover.shandy.runtime.VulkanStorageTextureUsage;
import org.lwjgl.vulkan.VK10;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Translates Shandy's private texture usage marker into Vulkan storage-image usage. */
@Mixin(targets = "com.mojang.renderpearl.backend.vulkan.VulkanConst")
public abstract class VulkanStorageTextureUsageMixin {
    @Inject(method = "textureUsageToVk(ILcom/mojang/renderpearl/api/GpuFormat;)I",
            at = @At("RETURN"), cancellable = true)
    private static void shandy$addStorageImageUsage(
            int usage, GpuFormat format, CallbackInfoReturnable<Integer> cir) {
        if (VulkanStorageTextureUsage.requested(usage)) {
            cir.setReturnValue(cir.getReturnValue() | VK10.VK_IMAGE_USAGE_STORAGE_BIT);
        }
    }
}
