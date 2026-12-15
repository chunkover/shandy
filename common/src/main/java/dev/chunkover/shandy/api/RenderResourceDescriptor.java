package dev.chunkover.shandy.api;

import java.util.Objects;
import java.util.Set;

/** Loader-neutral description of a render-graph resource; contains no GPU handle. */
public record RenderResourceDescriptor(
        String id,
        Format format,
        int width,
        int height,
        int samples,
        Set<Usage> usages,
        Ownership ownership
) {
    public RenderResourceDescriptor {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(usages, "usages");
        Objects.requireNonNull(ownership, "ownership");
        if (!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
            throw new IllegalArgumentException("Resource id must be namespaced: " + id);
        }
        if (width < 0 || height < 0 || (width == 0) != (height == 0)) {
            throw new IllegalArgumentException("Dimensions must both be positive or both be unresolved (0)");
        }
        if (samples < 1) {
            throw new IllegalArgumentException("samples must be positive");
        }
        usages = Set.copyOf(usages);
        if (usages.isEmpty()) {
            throw new IllegalArgumentException("A resource must declare at least one usage");
        }
        if (ownership == Ownership.IMPORTED && !usages.contains(Usage.SAMPLED)) {
            throw new IllegalArgumentException("Imported resources must be sampleable");
        }
    }

    public enum Format { RGBA8, RGBA16F, DEPTH32F }
    public enum Usage { SAMPLED, COLOR_ATTACHMENT, DEPTH_ATTACHMENT, STORAGE }
    public enum Ownership { IMPORTED, TRANSIENT, PERSISTENT, HISTORY, EXPORTED }

    public boolean dimensionsResolved() {
        return width > 0;
    }
}
