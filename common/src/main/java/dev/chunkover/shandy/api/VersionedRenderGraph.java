package dev.chunkover.shandy.api;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * SSA-style render graph with explicit resource versions and typed pass slots.
 * Version zero denotes an externally seeded/imported value; graph-produced
 * values use positive versions.
 */
public record VersionedRenderGraph(List<RenderResourceDescriptor> resources, List<Pass> passes) {
    public VersionedRenderGraph {
        resources = List.copyOf(Objects.requireNonNull(resources, "resources"));
        passes = List.copyOf(Objects.requireNonNull(passes, "passes"));
        if (resources.stream().anyMatch(Objects::isNull) || passes.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Graph entries must not be null");
        }
    }

    public record ResourceVersion(String resourceId, int version) {
        public ResourceVersion {
            Objects.requireNonNull(resourceId, "resourceId");
            if (version < 0) throw new IllegalArgumentException("Resource version cannot be negative");
        }
        @Override public String toString() { return resourceId + "@" + version; }
    }

    /** Expected properties; zero dimensions mean that the slot accepts any resolved size. */
    public record SlotType(Set<RenderResourceDescriptor.Format> formats,
                           int width, int height, int samples) {
        public SlotType {
            formats = Set.copyOf(Objects.requireNonNull(formats, "formats"));
            if (formats.isEmpty()) throw new IllegalArgumentException("A slot must accept at least one format");
            if (width < 0 || height < 0 || (width == 0) != (height == 0)) {
                throw new IllegalArgumentException("Slot dimensions must both be positive or both be wildcard (0)");
            }
            if (samples < 0) throw new IllegalArgumentException("Slot samples cannot be negative");
        }

        public static SlotType anyColor() {
            return new SlotType(Set.of(RenderResourceDescriptor.Format.RGBA8,
                    RenderResourceDescriptor.Format.RGBA16F), 0, 0, 0);
        }
    }

    public enum InputAccess { SAMPLED, ATTACHMENT_LOAD, STORAGE_READ }
    public enum PassKind { GRAPHICS, COMPUTE }

    public record InputSlot(String name, ResourceVersion resource, SlotType type, InputAccess access) {
        public InputSlot(String name, ResourceVersion resource, SlotType type) {
            this(name, resource, type, InputAccess.SAMPLED);
        }

        public InputSlot {
            requireSlotName(name);
            Objects.requireNonNull(resource, "resource");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(access, "access");
        }
    }

    public enum AttachmentLoadOp { LOAD, CLEAR, DONT_CARE }
    public enum AttachmentStoreOp { STORE, DISCARD }

    /** Loader-neutral clear values for color and depth/stencil attachments. */
    public record AttachmentClearValue(
            float red, float green, float blue, float alpha, float depth, int stencil) {
        public AttachmentClearValue {
            if (!Float.isFinite(red) || !Float.isFinite(green)
                    || !Float.isFinite(blue) || !Float.isFinite(alpha)
                    || !Float.isFinite(depth) || depth < 0.0f || depth > 1.0f) {
                throw new IllegalArgumentException("Attachment clear values must be finite and depth must be in [0, 1]");
            }
            if (stencil < 0 || stencil > 255) {
                throw new IllegalArgumentException("Stencil clear value must be in [0, 255]");
            }
        }

        public static AttachmentClearValue defaults() {
            return new AttachmentClearValue(0.0f, 0.0f, 0.0f, 0.0f, 1.0f, 0);
        }

        public static AttachmentClearValue color(float red, float green, float blue, float alpha) {
            return new AttachmentClearValue(red, green, blue, alpha, 1.0f, 0);
        }

        public static AttachmentClearValue depth(float depth) {
            return new AttachmentClearValue(0.0f, 0.0f, 0.0f, 0.0f, depth, 0);
        }
    }

    /** Explicit attachment behavior; defaults preserve conventional clear-and-store behavior. */
    public record AttachmentOps(
            AttachmentLoadOp load, AttachmentStoreOp store, AttachmentClearValue clearValue) {
        public AttachmentOps(AttachmentLoadOp load, AttachmentStoreOp store) {
            this(load, store, AttachmentClearValue.defaults());
        }

        public AttachmentOps {
            Objects.requireNonNull(load, "load");
            Objects.requireNonNull(store, "store");
            Objects.requireNonNull(clearValue, "clearValue");
        }

        public static AttachmentOps clearAndStore() {
            return new AttachmentOps(AttachmentLoadOp.CLEAR, AttachmentStoreOp.STORE);
        }

        /** Marker for storage writes, which do not use render-attachment load semantics. */
        public static AttachmentOps storageWrite() {
            return new AttachmentOps(AttachmentLoadOp.DONT_CARE, AttachmentStoreOp.STORE);
        }
    }

    public record OutputSlot(String name, ResourceVersion resource, SlotType type, AttachmentOps attachmentOps) {
        public OutputSlot(String name, ResourceVersion resource, SlotType type) {
            this(name, resource, type, AttachmentOps.clearAndStore());
        }

        public OutputSlot {
            requireSlotName(name);
            Objects.requireNonNull(resource, "resource");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(attachmentOps, "attachmentOps");
            if (resource.version() == 0) {
                throw new IllegalArgumentException("Graph outputs must create a positive resource version");
            }
        }
    }

    public record Pass(String id, List<InputSlot> inputs, List<OutputSlot> outputs, PassKind kind) {
        public Pass(String id, List<InputSlot> inputs, List<OutputSlot> outputs) {
            this(id, inputs, outputs, PassKind.GRAPHICS);
        }

        public Pass {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(kind, "kind");
            inputs = List.copyOf(Objects.requireNonNull(inputs, "inputs"));
            outputs = List.copyOf(Objects.requireNonNull(outputs, "outputs"));
            if (!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
                throw new IllegalArgumentException("Pass id must be namespaced: " + id);
            }
            if (inputs.isEmpty() && outputs.isEmpty()) {
                throw new IllegalArgumentException("A pass must have at least one input or output");
            }
            if (inputs.stream().anyMatch(Objects::isNull) || outputs.stream().anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException("Pass slots must not be null");
            }
            ensureUnique(inputs.stream().map(InputSlot::name).toList(), "input slot");
            ensureUnique(outputs.stream().map(OutputSlot::name).toList(), "output slot");
            ensureUnique(inputs.stream().map(s -> s.resource().toString()).toList(), "input resource version");
            ensureUnique(outputs.stream().map(s -> s.resource().toString()).toList(), "output resource version");
            Set<String> inputVersions = inputs.stream()
                    .map(slot -> slot.resource().toString()).collect(java.util.stream.Collectors.toSet());
            if (outputs.stream().anyMatch(slot -> inputVersions.contains(slot.resource().toString()))) {
                throw new IllegalArgumentException("A pass cannot read and write the same resource version");
            }
        }
    }

    private static void requireSlotName(String name) {
        Objects.requireNonNull(name, "name");
        if (!name.matches("[a-z][a-z0-9_]*")) throw new IllegalArgumentException("Invalid slot name: " + name);
    }

    private static void ensureUnique(List<String> values, String kind) {
        if (values.stream().distinct().count() != values.size()) {
            throw new IllegalArgumentException("Duplicate " + kind);
        }
    }
}
