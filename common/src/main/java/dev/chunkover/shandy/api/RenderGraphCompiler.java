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

/** Validates a declared graph and produces a deterministic dependency order. */
public final class RenderGraphCompiler {
    private RenderGraphCompiler() {}

    public static CompiledGraph compile(RenderGraph graph) {
        if (graph == null) throw new NullPointerException("graph");
        Map<String, RenderResourceDescriptor> resources = new LinkedHashMap<>();
        for (RenderResourceDescriptor resource : graph.resources()) {
            if (resources.putIfAbsent(resource.id(), resource) != null) {
                throw new IllegalArgumentException("Duplicate resource: " + resource.id());
            }
        }

        Map<String, RenderGraph.Pass> passes = new LinkedHashMap<>();
        for (RenderGraph.Pass pass : graph.passes()) {
            if (passes.putIfAbsent(pass.id(), pass) != null) {
                throw new IllegalArgumentException("Duplicate pass: " + pass.id());
            }
            for (String id : concat(pass.reads(), pass.writes())) {
                if (!resources.containsKey(id)) {
                    throw new IllegalArgumentException("Pass " + pass.id() + " references unknown resource " + id);
                }
            }
            for (String id : pass.reads()) {
                if (!resources.get(id).usages().contains(RenderResourceDescriptor.Usage.SAMPLED)) {
                    throw new IllegalArgumentException("Pass " + pass.id() + " reads non-sampleable resource " + id);
                }
            }
            for (String id : pass.writes()) {
                RenderResourceDescriptor resource = resources.get(id);
                if (resource.ownership() == RenderResourceDescriptor.Ownership.IMPORTED) {
                    throw new IllegalArgumentException("Imported resource cannot be written: " + id);
                }
                RenderResourceDescriptor.Usage required = resource.format() == RenderResourceDescriptor.Format.DEPTH32F
                        ? RenderResourceDescriptor.Usage.DEPTH_ATTACHMENT
                        : RenderResourceDescriptor.Usage.COLOR_ATTACHMENT;
                if (!resource.usages().contains(required)) {
                    throw new IllegalArgumentException("Pass " + pass.id() + " writes resource " + id
                            + " without " + required + " usage");
                }
            }
        }

        Map<String, Set<String>> writers = new HashMap<>();
        Map<String, Set<String>> readers = new HashMap<>();
        resources.keySet().forEach(id -> { writers.put(id, new HashSet<>()); readers.put(id, new HashSet<>()); });
        for (RenderGraph.Pass pass : passes.values()) {
            pass.writes().forEach(id -> writers.get(id).add(pass.id()));
            pass.reads().forEach(id -> readers.get(id).add(pass.id()));
        }

        Map<String, Set<String>> outgoing = new HashMap<>();
        Map<String, Integer> indegree = new HashMap<>();
        passes.keySet().forEach(id -> { outgoing.put(id, new HashSet<>()); indegree.put(id, 0); });
        for (String resourceId : resources.keySet()) {
            Set<String> resourceWriters = writers.get(resourceId);
            if (resourceWriters.size() > 1) {
                throw new IllegalArgumentException("Resource has multiple writers: " + resourceId);
            }
            if (resourceWriters.isEmpty() && !readers.get(resourceId).isEmpty()
                    && resources.get(resourceId).ownership() != RenderResourceDescriptor.Ownership.IMPORTED
                    && resources.get(resourceId).ownership() != RenderResourceDescriptor.Ownership.HISTORY) {
                throw new IllegalArgumentException("Resource is read before it is produced: " + resourceId);
            }
            if (!resourceWriters.isEmpty()) {
                String writer = resourceWriters.iterator().next();
                for (String reader : readers.get(resourceId)) {
                    if (!reader.equals(writer) && outgoing.get(writer).add(reader)) {
                        indegree.compute(reader, (key, value) -> value + 1);
                    }
                }
            }
        }

        PriorityQueue<String> ready = new PriorityQueue<>(Comparator.naturalOrder());
        indegree.forEach((id, degree) -> { if (degree == 0) ready.add(id); });
        List<RenderGraph.Pass> ordered = new ArrayList<>();
        while (!ready.isEmpty()) {
            String id = ready.remove();
            ordered.add(passes.get(id));
            for (String next : outgoing.get(id)) {
                int degree = indegree.compute(next, (key, value) -> value - 1);
                if (degree == 0) ready.add(next);
            }
        }
        if (ordered.size() != passes.size()) {
            throw new IllegalArgumentException("Render graph contains a dependency cycle");
        }
        return new CompiledGraph(List.copyOf(ordered), List.copyOf(resources.values()));
    }

    private static List<String> concat(List<String> a, List<String> b) {
        List<String> result = new ArrayList<>(a.size() + b.size());
        result.addAll(a); result.addAll(b); return result;
    }

    public record CompiledGraph(List<RenderGraph.Pass> orderedPasses,
                                List<RenderResourceDescriptor> resources) {
        public CompiledGraph {
            orderedPasses = List.copyOf(orderedPasses);
            resources = List.copyOf(resources);
        }
    }
}
