package dev.chunkover.shandy.neoforge.mixin;

import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exposes the device identity of RenderPearl's direct Vulkan buffer implementation. */
@Mixin(VulkanGpuBuffer.Direct.class)
public interface VulkanGpuBufferDirectAccessor {
    @Accessor("device")
    VulkanDevice shandy$getDevice();
}
