package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ComputeLimits;

/**
 * Implemented by the loader mixin on RenderPearl's VulkanDevice.
 *
 * <p>The values are copied during device construction because RenderPearl does
 * not expose its selected VulkanPhysicalDevice from VulkanDevice.</p>
 */
public interface VulkanComputeLimitsAccess {
    ComputeLimits shandy$getComputeLimits();
}
