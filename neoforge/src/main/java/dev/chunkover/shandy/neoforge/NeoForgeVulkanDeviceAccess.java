package dev.chunkover.shandy.neoforge;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.api.GpuDeviceBackend;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import dev.chunkover.shandy.api.ComputeLimits;
import dev.chunkover.shandy.runtime.VulkanComputeLimitsAccess;
import dev.chunkover.shandy.neoforge.mixin.VulkanDeviceAccessor;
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

    static Optional<ComputeLimits> activeComputeLimits() {
        return activeDevice().map(device ->
                ((VulkanComputeLimitsAccess) device).shandy$getComputeLimits());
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
    static Optional<dev.chunkover.shandy.runtime.VulkanQueueTopology> activeQueueTopology() {
        return activeDevice().map(device -> {
            var graphics = device.graphicsQueue();
            var compute = device.computeQueue();
            var transfer = device.transferQueue();
            return new dev.chunkover.shandy.runtime.VulkanQueueTopology(
                    graphics.queueFamilyIndex(),
                    compute.queueFamilyIndex(),
                    transfer.queueFamilyIndex(),
                    graphics.vkQueue().address() == compute.vkQueue().address(),
                    graphics.vkQueue().address() == transfer.vkQueue().address(),
                    compute.vkQueue().address() == transfer.vkQueue().address()
            );
        });
    }

    /** Returns RenderPearl's device-owned graphics command encoder. */
    static Optional<VulkanCommandEncoder> activeGraphicsEncoder() {
        return activeDevice().map(device ->
                ((dev.chunkover.shandy.neoforge.mixin.VulkanDeviceAccessor) device)
                        .shandy$getCommandEncoder());
    }

    /**
     * Returns RenderPearl's device-owned graphics command encoder only when
     * its queue family is also the device's compute queue family.
     */
    static Optional<VulkanCommandEncoder> activeSharedGraphicsComputeEncoder() {
        return activeDevice()
                .filter(device -> device.graphicsQueue().queueFamilyIndex()
                        == device.computeQueue().queueFamilyIndex())
                .map(device -> ((dev.chunkover.shandy.neoforge.mixin.VulkanDeviceAccessor) device).shandy$getCommandEncoder());
    }

}
