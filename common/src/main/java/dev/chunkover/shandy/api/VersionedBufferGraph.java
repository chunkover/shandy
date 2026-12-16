package dev.chunkover.shandy.api;

import java.util.List;
import java.util.Objects;

/** SSA-style graph of typed buffer resources, kept distinct from texture resources. */
public record VersionedBufferGraph(List<BufferResourceDescriptor> resources, List<Pass> passes) {
    public VersionedBufferGraph {
        resources = List.copyOf(Objects.requireNonNull(resources, "resources"));
        passes = List.copyOf(Objects.requireNonNull(passes, "passes"));
        if (resources.stream().anyMatch(Objects::isNull) || passes.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Buffer graph entries must not be null");
        }
    }

    public record BufferVersion(String resourceId, int version) {
        public BufferVersion {
            Objects.requireNonNull(resourceId, "resourceId");
            if (!resourceId.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
                throw new IllegalArgumentException("Buffer resource id must be namespaced: " + resourceId);
            }
            if (version < 0) throw new IllegalArgumentException("Buffer version cannot be negative");
        }
        @Override public String toString() { return resourceId + "@" + version; }
    }

    public enum ReadAccess { UNIFORM, STORAGE, VERTEX, INDEX, INDIRECT, COPY_SOURCE }
    public enum WriteAccess { STORAGE, COPY_DESTINATION }
    public enum PassKind { GRAPHICS, COMPUTE, TRANSFER }

    public record InputSlot(String name, BufferVersion resource, ReadAccess access) {
        public InputSlot {
            requireName(name);
            Objects.requireNonNull(resource, "resource");
            Objects.requireNonNull(access, "access");
        }
    }

    public record OutputSlot(String name, BufferVersion resource, WriteAccess access) {
        public OutputSlot {
            requireName(name);
            Objects.requireNonNull(resource, "resource");
            Objects.requireNonNull(access, "access");
            if (resource.version() == 0) throw new IllegalArgumentException("Buffer outputs require positive versions");
        }
    }

    public record Pass(String id, PassKind kind, List<InputSlot> inputs, List<OutputSlot> outputs) {
        public Pass {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(kind, "kind");
            inputs = List.copyOf(Objects.requireNonNull(inputs, "inputs"));
            outputs = List.copyOf(Objects.requireNonNull(outputs, "outputs"));
            if (!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
                throw new IllegalArgumentException("Pass id must be namespaced: " + id);
            }
            if (inputs.isEmpty() && outputs.isEmpty()) throw new IllegalArgumentException("Buffer pass cannot be empty");
            if (inputs.stream().anyMatch(Objects::isNull) || outputs.stream().anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException("Buffer pass slots cannot be null");
            }
            unique(inputs.stream().map(InputSlot::name).toList(), "input slot");
            unique(outputs.stream().map(OutputSlot::name).toList(), "output slot");
            unique(inputs.stream().map(s -> s.resource().toString()).toList(), "input version");
            unique(outputs.stream().map(s -> s.resource().toString()).toList(), "output version");
            var reads = inputs.stream().map(s -> s.resource().toString()).collect(java.util.stream.Collectors.toSet());
            if (outputs.stream().anyMatch(s -> reads.contains(s.resource().toString()))) {
                throw new IllegalArgumentException("A pass cannot read and write the same buffer version");
            }
            if (kind == PassKind.GRAPHICS && inputs.stream().anyMatch(s -> s.access() == ReadAccess.STORAGE)) {
                throw new IllegalArgumentException("Graphics passes cannot declare storage-buffer reads");
            }
            if (kind == PassKind.COMPUTE && inputs.stream().anyMatch(s ->
                    s.access() == ReadAccess.VERTEX || s.access() == ReadAccess.INDEX
                            || s.access() == ReadAccess.INDIRECT)) {
                throw new IllegalArgumentException("Compute passes cannot declare graphics/indirect inputs");
            }
            if (kind == PassKind.GRAPHICS && outputs.stream().anyMatch(
                    s -> s.access() != WriteAccess.COPY_DESTINATION)) {
                throw new IllegalArgumentException("Graphics buffer outputs currently require explicit transfer destinations");
            }
            if (kind == PassKind.COMPUTE && outputs.stream().anyMatch(
                    s -> s.access() != WriteAccess.STORAGE)) {
                throw new IllegalArgumentException("Compute buffer outputs must use STORAGE access");
            }
            if (kind == PassKind.TRANSFER && outputs.stream().anyMatch(
                    s -> s.access() != WriteAccess.COPY_DESTINATION)) {
                throw new IllegalArgumentException("Transfer buffer outputs must use COPY_DESTINATION access");
            }
            if (kind == PassKind.TRANSFER && inputs.stream().anyMatch(s ->
                    s.access() != ReadAccess.COPY_SOURCE)
                    || kind == PassKind.TRANSFER && outputs.stream().anyMatch(s ->
                            s.access() != WriteAccess.COPY_DESTINATION)) {
                throw new IllegalArgumentException("Transfer passes only support copy-source and copy-destination slots");
            }
        }
    }

    private static void requireName(String name) {
        Objects.requireNonNull(name, "name");
        if (!name.matches("[a-z][a-z0-9_]*")) throw new IllegalArgumentException("Invalid slot name: " + name);
    }

    private static void unique(List<String> values, String label) {
        if (values.stream().distinct().count() != values.size()) {
            throw new IllegalArgumentException("Duplicate " + label);
        }
    }
}
