package dev.chunkover.shandy.runtime;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VulkanQueueTopologyTest {
    @Test
    void distinguishesQueueHandleSharingFromFamilySharing() {
        VulkanQueueTopology topology = new VulkanQueueTopology(
                2, 2, 3,
                false, false, false
        );

        assertTrue(topology.graphicsAndComputeShareFamily());
        assertFalse(topology.graphicsAndComputeShareQueue());
        assertTrue(topology.hasDistinctComputeQueue());
        assertFalse(topology.hasDedicatedComputeFamily());
        assertFalse(topology.graphicsAndTransferShareFamily());
    }

    @Test
    void identifiesDedicatedComputeFamily() {
        VulkanQueueTopology topology = new VulkanQueueTopology(
                0, 1, 2,
                false, false, false
        );

        assertFalse(topology.graphicsAndComputeShareFamily());
        assertTrue(topology.hasDedicatedComputeFamily());
        assertTrue(topology.hasDistinctComputeQueue());
    }

    @Test
    void rejectsImpossibleSharedQueueAcrossFamilies() {
        assertThrows(IllegalArgumentException.class, () ->
                new VulkanQueueTopology(0, 1, 2, true, false, false));
    }

    @Test
    void allowsAllRolesToShareOneQueue() {
        VulkanQueueTopology topology = new VulkanQueueTopology(
                0, 0, 0,
                true, true, true
        );

        assertTrue(topology.graphicsAndComputeShareQueue());
        assertTrue(topology.graphicsAndTransferShareQueue());
        assertTrue(topology.computeAndTransferShareQueue());
        assertFalse(topology.hasDistinctComputeQueue());
        assertFalse(topology.hasDedicatedComputeFamily());
    }
}
