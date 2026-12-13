package dev.chunkover.shandy.runtime;

import java.util.Objects;

/**
 * Opaque, loader-neutral reference to a backend-managed resource.
 *
 * <p>The handle intentionally does not expose a Minecraft or GPU object.
 * The owner determines who may destroy the underlying allocation; the
 * lifetime class determines how long the resource is intended to remain
 * available. Exporting or borrowing a handle does not transfer ownership.</p>
 *
 * @param id stable identifier within the owning backend
 * @param owner component responsible for destroying the underlying resource
 * @param lifetime intended resource lifetime class
 * @param epoch generation in which this handle was issued
 */
public record ResourceHandle(
        String id,
        ResourceOwner owner,
        ResourceLifetime lifetime,
        ResourceEpochToken epoch
) {
    public ResourceHandle {
        Objects.requireNonNull(id, "id");
        if (id.isBlank()) {
            throw new IllegalArgumentException("Resource id must not be blank");
        }
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(lifetime, "lifetime");
        Objects.requireNonNull(epoch, "epoch");
    }
}
