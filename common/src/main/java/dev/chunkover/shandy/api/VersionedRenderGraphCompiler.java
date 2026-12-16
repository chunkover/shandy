package dev.chunkover.shandy.api;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/** Validates typed SSA resource versions and emits deterministic pass order. */
public final class VersionedRenderGraphCompiler {
    private VersionedRenderGraphCompiler() {}

    public static CompiledGraph compile(VersionedRenderGraph graph) {
        if (graph == null) throw new NullPointerException("graph");
        Map<String, RenderResourceDescriptor> resources = new LinkedHashMap<>();
        for (var resource : graph.resources()) {
            if (resources.putIfAbsent(resource.id(), resource) != null) {
                throw new IllegalArgumentException("Duplicate resource: " + resource.id());
            }
        }

        Map<String, VersionedRenderGraph.Pass> passes = new LinkedHashMap<>();
        Map<VersionedRenderGraph.ResourceVersion, String> producers = new HashMap<>();
        for (var pass : graph.passes()) {
            if (passes.putIfAbsent(pass.id(), pass) != null) {
                throw new IllegalArgumentException("Duplicate pass: " + pass.id());
            }
            for (var input : pass.inputs()) {
                var descriptor = requireResource(resources, pass.id(), input.resource());
                requireSlotCompatibility(pass.id(), input.name(), input.type(), descriptor);
                var requiredInputUsage = switch (input.access()) {
                    case SAMPLED -> RenderResourceDescriptor.Usage.SAMPLED;
                    case STORAGE_READ -> RenderResourceDescriptor.Usage.STORAGE;
                    case ATTACHMENT_LOAD -> descriptor.format() == RenderResourceDescriptor.Format.DEPTH32F
                            ? RenderResourceDescriptor.Usage.DEPTH_ATTACHMENT
                            : RenderResourceDescriptor.Usage.COLOR_ATTACHMENT;
                };
                if (pass.kind() == VersionedRenderGraph.PassKind.GRAPHICS
                        && input.access() == VersionedRenderGraph.InputAccess.STORAGE_READ) {
                    throw new IllegalArgumentException("Graphics pass cannot declare STORAGE_READ input: "
                            + pass.id() + "." + input.name());
                }
                if (pass.kind() == VersionedRenderGraph.PassKind.COMPUTE
                        && input.access() == VersionedRenderGraph.InputAccess.ATTACHMENT_LOAD) {
                    throw new IllegalArgumentException("Compute pass cannot declare attachment-load input: "
                            + pass.id() + "." + input.name());
                }
                if (!descriptor.usages().contains(requiredInputUsage)) {
                    throw new IllegalArgumentException("Input slot " + pass.id() + "." + input.name()
                            + " requires " + requiredInputUsage + " usage on " + input.resource());
                }
                if (input.resource().version() == 0
                        && descriptor.ownership() != RenderResourceDescriptor.Ownership.IMPORTED
                        && descriptor.ownership() != RenderResourceDescriptor.Ownership.HISTORY) {
                    throw new IllegalArgumentException("Version zero must be seeded by IMPORTED or HISTORY: "
                            + input.resource());
                }
            }
            for (var output : pass.outputs()) {
                var descriptor = requireResource(resources, pass.id(), output.resource());
                requireSlotCompatibility(pass.id(), output.name(), output.type(), descriptor);
                if (descriptor.ownership() == RenderResourceDescriptor.Ownership.IMPORTED) {
                    throw new IllegalArgumentException("Imported resource cannot be written: " + output.resource());
                }
                var required = pass.kind() == VersionedRenderGraph.PassKind.COMPUTE
                        ? RenderResourceDescriptor.Usage.STORAGE
                        : descriptor.format() == RenderResourceDescriptor.Format.DEPTH32F
                                ? RenderResourceDescriptor.Usage.DEPTH_ATTACHMENT
                                : RenderResourceDescriptor.Usage.COLOR_ATTACHMENT;
                if (!descriptor.usages().contains(required)) {
                    throw new IllegalArgumentException("Output slot " + pass.id() + "." + output.name()
                            + " requires " + required + " usage on " + output.resource());
                }
                if (pass.kind() == VersionedRenderGraph.PassKind.COMPUTE
                        && output.attachmentOps().load() != VersionedRenderGraph.AttachmentLoadOp.DONT_CARE) {
                    throw new IllegalArgumentException("Compute storage outputs must use DONT_CARE attachment load semantics: "
                            + pass.id() + "." + output.name());
                }
                if (pass.kind() == VersionedRenderGraph.PassKind.GRAPHICS
                        && descriptor.usages().contains(RenderResourceDescriptor.Usage.STORAGE)
                        && !descriptor.usages().contains(required)) {
                    throw new IllegalArgumentException("Graphics output is not a render attachment: " + output.resource());
                }
                String previous = producers.putIfAbsent(output.resource(), pass.id());
                if (previous != null) {
                    throw new IllegalArgumentException("Resource version has multiple producers: "
                            + output.resource() + " (" + previous + ", " + pass.id() + ")");
                }
            }
        }

        Set<VersionedRenderGraph.ResourceVersion> consumedVersions = new HashSet<>();
        for (var pass : passes.values()) {
            for (var input : pass.inputs()) consumedVersions.add(input.resource());
        }
        for (var pass : passes.values()) {
            for (var input : pass.inputs()) {
                if (input.access() == VersionedRenderGraph.InputAccess.ATTACHMENT_LOAD) {
                    boolean pairedOutput = pass.outputs().stream().anyMatch(output ->
                            output.resource().resourceId().equals(input.resource().resourceId())
                                    && output.resource().version() == input.resource().version() + 1
                                    && output.attachmentOps().load()
                                            == VersionedRenderGraph.AttachmentLoadOp.LOAD);
                    if (!pairedOutput) {
                        throw new IllegalArgumentException("ATTACHMENT_LOAD input " + input.resource()
                                + " must pair with a LOAD output for the next version in the same pass");
                    }
                }
            }
        }
        for (var pass : passes.values()) {
            for (var output : pass.outputs()) {
                var ops = output.attachmentOps();
                if (output.resource().version() > 1) {
                    var previous = new VersionedRenderGraph.ResourceVersion(
                            output.resource().resourceId(), output.resource().version() - 1);
                    if (pass.inputs().stream().noneMatch(input -> input.resource().equals(previous))) {
                        throw new IllegalArgumentException("Producing " + output.resource()
                                + " requires consuming previous version " + previous
                                + " in the same pass");
                    }
                }
                if (ops.load() == VersionedRenderGraph.AttachmentLoadOp.LOAD) {
                    var previous = new VersionedRenderGraph.ResourceVersion(
                            output.resource().resourceId(), output.resource().version() - 1);
                    if (pass.inputs().stream().noneMatch(input -> input.resource().equals(previous)
                            && input.access() == VersionedRenderGraph.InputAccess.ATTACHMENT_LOAD)) {
                        throw new IllegalArgumentException("Attachment LOAD for " + output.resource()
                                + " requires an ATTACHMENT_LOAD input for previous version " + previous);
                    }
                }
                if (ops.store() == VersionedRenderGraph.AttachmentStoreOp.DISCARD
                        && consumedVersions.contains(output.resource())) {
                    throw new IllegalArgumentException("Discarded attachment output is consumed: "
                            + output.resource());
                }
                var descriptor = resources.get(output.resource().resourceId());
                if (ops.store() == VersionedRenderGraph.AttachmentStoreOp.DISCARD
                        && descriptor.ownership() == RenderResourceDescriptor.Ownership.EXPORTED) {
                    throw new IllegalArgumentException("Exported attachment output cannot be discarded: "
                            + output.resource());
                }
            }
        }

        Map<String, Set<String>> outgoing = new HashMap<>();
        Map<String, Integer> indegree = new HashMap<>();
        passes.keySet().forEach(id -> { outgoing.put(id, new HashSet<>()); indegree.put(id, 0); });
        for (var pass : passes.values()) {
            for (var input : pass.inputs()) {
                String producer = producers.get(input.resource());
                if (producer == null) {
                    if (input.resource().version() != 0) {
                        throw new IllegalArgumentException("Resource version has no producer: " + input.resource());
                    }
                } else if (!producer.equals(pass.id()) && outgoing.get(producer).add(pass.id())) {
                    indegree.compute(pass.id(), (key, value) -> value + 1);
                }
            }
        }

        PriorityQueue<String> ready = new PriorityQueue<>(Comparator.naturalOrder());
        indegree.forEach((id, degree) -> { if (degree == 0) ready.add(id); });
        List<VersionedRenderGraph.Pass> ordered = new ArrayList<>();
        while (!ready.isEmpty()) {
            String id = ready.remove();
            ordered.add(passes.get(id));
            for (String next : outgoing.get(id)) {
                int degree = indegree.compute(next, (key, value) -> value - 1);
                if (degree == 0) ready.add(next);
            }
        }
        if (ordered.size() != passes.size()) {
            throw new IllegalArgumentException("Versioned render graph contains a dependency cycle");
        }
        return new CompiledGraph(ordered, graph.resources());
    }

    private static RenderResourceDescriptor requireResource(
            Map<String, RenderResourceDescriptor> resources,
            String passId, VersionedRenderGraph.ResourceVersion version) {
        var descriptor = resources.get(version.resourceId());
        if (descriptor == null) {
            throw new IllegalArgumentException("Pass " + passId
                    + " references unknown resource " + version.resourceId());
        }
        return descriptor;
    }

    private static void requireSlotCompatibility(String passId, String slot,
            VersionedRenderGraph.SlotType type, RenderResourceDescriptor resource) {
        if (!type.formats().contains(resource.format())) {
            throw new IllegalArgumentException("Slot " + passId + "." + slot + " does not accept format "
                    + resource.format());
        }
        if (type.width() != 0 && (resource.width() != type.width() || resource.height() != type.height())) {
            throw new IllegalArgumentException("Slot " + passId + "." + slot + " expects "
                    + type.width() + "x" + type.height() + " but resource is "
                    + resource.width() + "x" + resource.height());
        }
        if (type.samples() != 0 && resource.samples() != type.samples()) {
            throw new IllegalArgumentException("Slot " + passId + "." + slot + " expects "
                    + type.samples() + " samples but resource has " + resource.samples());
        }
        if (!resource.dimensionsResolved() && type.width() != 0) {
            throw new IllegalArgumentException("Slot " + passId + "." + slot
                    + " requires resolved dimensions");
        }
    }

    public record CompiledGraph(List<VersionedRenderGraph.Pass> orderedPasses,
                                 List<RenderResourceDescriptor> resources) {
        public CompiledGraph {
            orderedPasses = List.copyOf(orderedPasses);
            resources = List.copyOf(resources);
        }
    }
}
