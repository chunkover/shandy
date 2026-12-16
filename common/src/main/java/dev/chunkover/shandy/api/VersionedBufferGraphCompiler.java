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

/** Validates buffer usages and orders SSA buffer passes deterministically. */
public final class VersionedBufferGraphCompiler {
    private VersionedBufferGraphCompiler() {}

    public static CompiledGraph compile(VersionedBufferGraph graph) {
        if (graph == null) throw new NullPointerException("graph");
        Map<String, BufferResourceDescriptor> resources = new LinkedHashMap<>();
        for (var descriptor : graph.resources()) {
            if (resources.putIfAbsent(descriptor.id(), descriptor) != null) {
                throw new IllegalArgumentException("Duplicate buffer resource: " + descriptor.id());
            }
        }
        Map<String, VersionedBufferGraph.Pass> passes = new LinkedHashMap<>();
        Map<VersionedBufferGraph.BufferVersion, String> producers = new HashMap<>();
        for (var pass : graph.passes()) {
            if (passes.putIfAbsent(pass.id(), pass) != null) throw new IllegalArgumentException("Duplicate pass: " + pass.id());
            for (var input : pass.inputs()) {
                var descriptor = require(resources, pass.id(), input.resource());
                var usage = switch (input.access()) {
                    case UNIFORM -> BufferResourceDescriptor.Usage.UNIFORM;
                    case STORAGE -> BufferResourceDescriptor.Usage.STORAGE;
                    case VERTEX -> BufferResourceDescriptor.Usage.VERTEX;
                    case INDEX -> BufferResourceDescriptor.Usage.INDEX;
                    case INDIRECT -> BufferResourceDescriptor.Usage.INDIRECT;
                    case COPY_SOURCE -> BufferResourceDescriptor.Usage.COPY_SOURCE;
                };
                if (!descriptor.usages().contains(usage)) {
                    throw new IllegalArgumentException("Input " + pass.id() + "." + input.name()
                            + " requires " + usage + " on " + input.resource());
                }
                if (input.resource().version() == 0
                        && descriptor.lifetime() == BufferResourceDescriptor.Lifetime.TRANSIENT) {
                    throw new IllegalArgumentException("Transient buffer version zero must be produced by the graph: "
                            + input.resource());
                }
            }
            for (var output : pass.outputs()) {
                var descriptor = require(resources, pass.id(), output.resource());
                if (descriptor.lifetime() == BufferResourceDescriptor.Lifetime.PERSISTENT
                        && output.resource().version() > 1) {
                    // Persistent buffers may be versioned; their owner remains outside graph allocation.
                }
                var usage = output.access() == VersionedBufferGraph.WriteAccess.STORAGE
                        ? BufferResourceDescriptor.Usage.STORAGE
                        : BufferResourceDescriptor.Usage.COPY_DESTINATION;
                if (!descriptor.usages().contains(usage)) {
                    throw new IllegalArgumentException("Output " + pass.id() + "." + output.name()
                            + " requires " + usage + " on " + output.resource());
                }
                if (pass.kind() == VersionedBufferGraph.PassKind.TRANSFER
                        && output.access() != VersionedBufferGraph.WriteAccess.COPY_DESTINATION) {
                    throw new IllegalArgumentException("Transfer output must be COPY_DESTINATION");
                }
                if (pass.kind() == VersionedBufferGraph.PassKind.TRANSFER) {
                    var sourceSlot = pass.inputs().getFirst();
                    var sourceDescriptor = require(resources, pass.id(), sourceSlot.resource());
                    if (pass.transferRegion().isPresent()) {
                        var region = pass.transferRegion().get();
                        if (region.sourceOffset() > sourceDescriptor.byteSize()
                                || region.length() > sourceDescriptor.byteSize() - region.sourceOffset()) {
                            throw new IllegalArgumentException(
                                    "Transfer source region exceeds buffer size in " + pass.id());
                        }
                        if (region.destinationOffset() > descriptor.byteSize()
                                || region.length() > descriptor.byteSize() - region.destinationOffset()) {
                            throw new IllegalArgumentException(
                                    "Transfer destination region exceeds buffer size in " + pass.id());
                        }
                    } else if (sourceDescriptor.byteSize() != descriptor.byteSize()) {
                        throw new IllegalArgumentException(
                                "Whole-buffer transfer requires equal source and destination sizes in " + pass.id());
                    }
                }
                String previous = producers.putIfAbsent(output.resource(), pass.id());
                if (previous != null) throw new IllegalArgumentException("Multiple producers for " + output.resource());
            }
        }

        for (var pass : passes.values()) {
            for (var output : pass.outputs()) {
                if (output.resource().version() > 1) {
                    var previous = new VersionedBufferGraph.BufferVersion(
                            output.resource().resourceId(), output.resource().version() - 1);
                    if (pass.inputs().stream().noneMatch(input -> input.resource().equals(previous))) {
                        throw new IllegalArgumentException("Producing " + output.resource()
                                + " requires previous version " + previous + " as an input");
                    }
                }
            }
        }

        Map<String, Set<String>> outgoing = new HashMap<>();
        Map<String, Integer> indegree = new HashMap<>();
        passes.keySet().forEach(id -> { outgoing.put(id, new HashSet<>()); indegree.put(id, 0); });
        for (var pass : passes.values()) {
            for (var input : pass.inputs()) {
                String producer = producers.get(input.resource());
                if (producer == null && input.resource().version() != 0) {
                    throw new IllegalArgumentException("Buffer version has no producer: " + input.resource());
                }
                if (producer != null && !producer.equals(pass.id()) && outgoing.get(producer).add(pass.id())) {
                    indegree.compute(pass.id(), (key, value) -> value + 1);
                }
            }
        }
        PriorityQueue<String> ready = new PriorityQueue<>(Comparator.naturalOrder());
        indegree.forEach((id, degree) -> { if (degree == 0) ready.add(id); });
        List<VersionedBufferGraph.Pass> ordered = new ArrayList<>();
        while (!ready.isEmpty()) {
            String id = ready.remove();
            ordered.add(passes.get(id));
            for (String next : outgoing.get(id)) {
                int degree = indegree.compute(next, (key, value) -> value - 1);
                if (degree == 0) ready.add(next);
            }
        }
        if (ordered.size() != passes.size()) throw new IllegalArgumentException("Buffer graph contains a dependency cycle");
        return new CompiledGraph(ordered, graph.resources());
    }

    private static BufferResourceDescriptor require(Map<String, BufferResourceDescriptor> resources,
            String pass, VersionedBufferGraph.BufferVersion version) {
        var descriptor = resources.get(version.resourceId());
        if (descriptor == null) throw new IllegalArgumentException(
                "Pass " + pass + " references unknown buffer " + version);
        return descriptor;
    }

    public record CompiledGraph(List<VersionedBufferGraph.Pass> orderedPasses,
                                List<BufferResourceDescriptor> resources) {
        public CompiledGraph {
            orderedPasses = List.copyOf(orderedPasses);
            resources = List.copyOf(resources);
        }
    }
}
