package dev.chunkover.shandy.runtime;

/**
 * Component responsible for the underlying resource's destruction.
 *
 * <p>Borrowing or exporting a handle does not by itself transfer ownership.</p>
 */
public enum ResourceOwner {
    /** Created and destroyed by Minecraft. */
    MINECRAFT,

    /** Created and destroyed by Shandy's backend/resource manager. */
    SHANDY,

    /** Created and destroyed by another mod or integration. */
    EXTERNAL
}
