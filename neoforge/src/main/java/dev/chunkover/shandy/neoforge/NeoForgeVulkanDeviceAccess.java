package dev.chunkover.shandy.neoforge;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.api.GpuDeviceBackend;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.frontend.FrontendGpuDevice;
import dev.chunkover.shandy.neoforge.mixin.FrontendGpuDeviceAccessor;

import java.util.Optional;

/**
 * Discovers the active Minecraft Vulkan device without reflection.
 *
 * <p>This is only a backend-access bridge. It does not imply that Shandy's
 * compute pipelines, descriptors, or dispatch implementation are available.</p>
 */
final class NeoForgeVulkanDeviceAccess {
    private NeoForgeVulkanDeviceAccess() {
    }

    static Optional<VulkanDevice> activeDevice() {
        RenderSystem.assertOnRenderThread();
        if (!(RenderSystem.getDevice() instanceof FrontendGpuDevice frontend)) {
            return Optional.empty();
        }
        GpuDeviceBackend backend = ((FrontendGpuDeviceAccessor) frontend).shandy$getBackend();
        return backend instanceof VulkanDevice vulkan
                ? Optional.of(vulkan)
                : Optional.empty();
    }
}
