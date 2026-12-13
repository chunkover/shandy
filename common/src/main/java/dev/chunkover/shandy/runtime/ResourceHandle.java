package dev.chunkover.shandy.runtime;

import java.util.Objects;
import java.util.UUID;

/**
 * Opaque, loader-neutral reference to a backend-managed resource.
 *
 * <p>The handle intentionally does not expose a Minecraft or GPU object.
 * The owner determines who may destroy the underlying allocation; the
 * lifetime class determines how long the resource is intended to remain
 * available. Exporting or borrowing a handle does not transfer ownership.</p>
 *
 * @param registryId identity of the registry that issued this handle
 * @param id stable identifier within the owning registry
 * @param owner component responsible for destroying the underlying resource
 * @param lifetime intended resource lifetime class
 * @param epoch generation in which this handle was issued
 */
public record ResourceHandle(
        UUID registryId,
        String id,
        ResourceOwner owner,
        ResourceLifetime lifetime,
        ResourceEpochToken epoch
) {
    public ResourceHandle {
        Objects.requireNonNull(registryId, "registryId");
        Objects.requireNonNull(id, "id");
        if (id.isBlank()) {
            throw new IllegalArgumentException("Resource id must not be blank");
        }
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(lifetime, "lifetime");
        Objects.requireNonNull(epoch, "epoch");
    }
}
