package dev.chunkover.shandy.neoforge.mixin;

import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanPhysicalDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanInstance;
import com.mojang.renderpearl.backend.vulkan.checkpoints.CheckpointExtension;
import com.mojang.renderpearl.backend.vulkan.init.FeatureSet;
import org.lwjgl.vulkan.VkDevice;
import dev.chunkover.shandy.api.ComputeLimits;
import dev.chunkover.shandy.runtime.VulkanComputeLimitsAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Captures Vulkan compute limits while RenderPearl's physical-device object is available. */
@Mixin(VulkanDevice.class)
public abstract class VulkanDeviceComputeLimitsMixin implements VulkanComputeLimitsAccess {
    @Unique
    private ComputeLimits shandy$computeLimits;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void shandy$captureComputeLimits(
            VulkanInstance instance,
            VulkanPhysicalDevice physicalDevice,
            FeatureSet enabledFeatureSet,
            VkDevice vkDevice,
            long vma,
            CheckpointExtension checkpointExtension,
            CallbackInfo callbackInfo) {
        var limits = physicalDevice.vkPhysicalDeviceProperties().limits();
        shandy$computeLimits = new ComputeLimits(
                limits.maxComputeWorkGroupSize(0),
                limits.maxComputeWorkGroupSize(1),
                limits.maxComputeWorkGroupSize(2),
                limits.maxComputeWorkGroupInvocations(),
                limits.maxComputeWorkGroupCount(0),
                limits.maxComputeWorkGroupCount(1),
                limits.maxComputeWorkGroupCount(2));
    }

    @Override
    public ComputeLimits shandy$getComputeLimits() {
        if (shandy$computeLimits == null) {
            throw new IllegalStateException("Vulkan compute limits were not captured during device initialization");
        }
        return shandy$computeLimits;
    }
}
