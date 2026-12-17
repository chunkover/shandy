package dev.chunkover.shandy.runtime;

/**
 * Immutable description of the queue arrangement exposed by an active Vulkan
 * device. This is diagnostic metadata only; it grants no queue submission or
 * synchronization rights.
 *
 * @param graphicsFamilyIndex graphics queue family index
 * @param computeFamilyIndex compute queue family index
 * @param transferFamilyIndex transfer queue family index
 * @param graphicsAndComputeShareQueue whether both roles use the same VkQueue handle
 * @param graphicsAndTransferShareQueue whether both roles use the same VkQueue handle
 * @param computeAndTransferShareQueue whether both roles use the same VkQueue handle
 */
public record VulkanQueueTopology(
        int graphicsFamilyIndex,
        int computeFamilyIndex,
        int transferFamilyIndex,
        boolean graphicsAndComputeShareQueue,
        boolean graphicsAndTransferShareQueue,
        boolean computeAndTransferShareQueue
) {
    public VulkanQueueTopology {
        if (graphicsFamilyIndex < 0 || computeFamilyIndex < 0 || transferFamilyIndex < 0) {
            throw new IllegalArgumentException("Vulkan queue family indexes must be non-negative");
        }
        if (graphicsAndComputeShareQueue && graphicsFamilyIndex != computeFamilyIndex) {
            throw new IllegalArgumentException("A shared graphics/compute queue must share its family");
        }
        if (graphicsAndTransferShareQueue && graphicsFamilyIndex != transferFamilyIndex) {
            throw new IllegalArgumentException("A shared graphics/transfer queue must share its family");
        }
        if (computeAndTransferShareQueue && computeFamilyIndex != transferFamilyIndex) {
            throw new IllegalArgumentException("A shared compute/transfer queue must share its family");
        }
    }

    public boolean graphicsAndComputeShareFamily() {
        return graphicsFamilyIndex == computeFamilyIndex;
    }

    public boolean graphicsAndTransferShareFamily() {
        return graphicsFamilyIndex == transferFamilyIndex;
    }

    public boolean computeAndTransferShareFamily() {
        return computeFamilyIndex == transferFamilyIndex;
    }

    /** True only when compute has a distinct queue handle, not merely a distinct family. */
    public boolean hasDistinctComputeQueue() {
        return !graphicsAndComputeShareQueue;
    }

    /** True only when compute is in a distinct queue family from graphics. */
    public boolean hasDedicatedComputeFamily() {
        return !graphicsAndComputeShareFamily();
    }
}
