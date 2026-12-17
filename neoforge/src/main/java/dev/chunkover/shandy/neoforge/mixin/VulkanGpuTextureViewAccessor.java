package dev.chunkover.shandy.neoforge.mixin;

import com.mojang.renderpearl.backend.vulkan.VulkanGpuTextureView;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Typed access to the owning Vulkan device for descriptor validation. */
@Mixin(VulkanGpuTextureView.class)
public interface VulkanGpuTextureViewAccessor {
    @Accessor("device")
    VulkanDevice shandy$getDevice();
}
