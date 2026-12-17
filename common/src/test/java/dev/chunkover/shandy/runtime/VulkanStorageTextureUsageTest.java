package dev.chunkover.shandy.runtime;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VulkanStorageTextureUsageTest {
    @Test
    void markerIsRecognizedWithoutTreatingOrdinaryTextureUsageAsStorage() {
        assertFalse(VulkanStorageTextureUsage.requested(0));
        assertFalse(VulkanStorageTextureUsage.requested(1));
        assertFalse(VulkanStorageTextureUsage.requested(1 << 4));
        assertTrue(VulkanStorageTextureUsage.requested(VulkanStorageTextureUsage.MARKER));
        assertTrue(VulkanStorageTextureUsage.requested(
                VulkanStorageTextureUsage.MARKER | (1 << 4)));
    }

    @Test
    void markerDoesNotOverlapRenderPearlTextureUsageBitRange() {
        assertEquals(0, VulkanStorageTextureUsage.MARKER & ((1 << 10) - 1));
        assertNotEquals(VulkanStorageBufferUsage.MARKER, VulkanStorageTextureUsage.MARKER);
    }
}
