package dev.chunkover.shandy.runtime;

/**
 * Internal marker forwarded through RenderPearl's texture factory.
 * The VulkanConst mixin translates it to VK_IMAGE_USAGE_STORAGE_BIT.
 *
 * <p>This marker is not a RenderPearl usage flag and must never be passed to
 * a non-Vulkan backend.</p>
 */
public final class VulkanStorageTextureUsage {
    /** Reserved Shandy-only bit outside RenderPearl's declared texture usage range. */
    public static final int MARKER = 1 << 29;

    private VulkanStorageTextureUsage() {}

    public static boolean requested(int usage) {
        return (usage & MARKER) != 0;
    }
}
