package dev.chunkover.shandy.neoforge.mixin;

import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Typed access to the device-owned encoder used by RenderPearl submissions. */
@Mixin(VulkanDevice.class)
public interface VulkanDeviceAccessor {
    @Accessor("commandEncoder")
    VulkanCommandEncoder shandy$getCommandEncoder();
}
