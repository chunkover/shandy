package dev.chunkover.shandy.neoforge.mixin;

import com.mojang.renderpearl.backend.vulkan.VulkanGpuSampler;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Typed access to the owning Vulkan device for descriptor validation. */
@Mixin(VulkanGpuSampler.class)
public interface VulkanGpuSamplerAccessor {
    @Accessor("device")
    VulkanDevice shandy$getDevice();
}
