package dev.chunkover.shandy.runtime;

/**
 * Internal usage marker forwarded through RenderPearl's Vulkan buffer factory.
 * The VulkanConst mixin translates it to VK_BUFFER_USAGE_STORAGE_BUFFER_BIT.
 *
 * <p>This marker is not a RenderPearl usage flag and must never be passed to
 * a non-Vulkan backend.</p>
 */
public final class VulkanStorageBufferUsage {
    /** Reserved Shandy-only bit outside RenderPearl's declared usage range. */
    public static final int MARKER = 1 << 30;

    private VulkanStorageBufferUsage() {}

    public static boolean requested(int usage) {
        return (usage & MARKER) != 0;
    }
}
