package dev.chunkover.shandy.api;

import java.util.List;
import java.util.Objects;

/** Immutable, loader-neutral render graph declaration. */
public record RenderGraph(List<RenderResourceDescriptor> resources, List<Pass> passes) {
    public RenderGraph {
        resources = List.copyOf(Objects.requireNonNull(resources, "resources"));
        passes = List.copyOf(Objects.requireNonNull(passes, "passes"));
        if (resources.stream().anyMatch(Objects::isNull) || passes.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Graph entries must not be null");
        }
    }

    public record Pass(String id, List<String> reads, List<String> writes) {
        public Pass {
            Objects.requireNonNull(id, "id");
            reads = List.copyOf(Objects.requireNonNull(reads, "reads"));
            writes = List.copyOf(Objects.requireNonNull(writes, "writes"));
            if (!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
                throw new IllegalArgumentException("Pass id must be namespaced: " + id);
            }
            if (reads.isEmpty() && writes.isEmpty()) {
                throw new IllegalArgumentException("A pass must read or write at least one resource");
            }
            if (reads.stream().anyMatch(Objects::isNull) || writes.stream().anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException("Resource references must not be null");
            }
            if (reads.stream().distinct().count() != reads.size()
                    || writes.stream().distinct().count() != writes.size()) {
                throw new IllegalArgumentException("A pass cannot repeat a resource reference");
            }
            if (reads.stream().anyMatch(writes::contains)) {
                throw new IllegalArgumentException("A pass cannot read and write the same resource version");
            }
        }
    }
}
