package dev.chunkover.shandy.runtime;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VulkanStorageBufferUsageTest {
    @Test
    void markerIsRecognizedWithoutTreatingOrdinaryUsageBitsAsStorage() {
        assertFalse(VulkanStorageBufferUsage.requested(0));
        assertFalse(VulkanStorageBufferUsage.requested(1));
        assertFalse(VulkanStorageBufferUsage.requested(1 << 9));
        assertTrue(VulkanStorageBufferUsage.requested(VulkanStorageBufferUsage.MARKER));
        assertTrue(VulkanStorageBufferUsage.requested(
                VulkanStorageBufferUsage.MARKER | (1 << 9)));
    }

    @Test
    void markerDoesNotOverlapRenderPearlUsageBitRange() {
        assertEquals(0, VulkanStorageBufferUsage.MARKER & ((1 << 10) - 1));
    }
}
