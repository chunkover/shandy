package dev.chunkover.shandy.api;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Computes deterministic live intervals and safe alias groups for transient
 * SSA resource versions. This is a CPU-only plan; it creates no GPU objects.
 */
public final class TransientResourcePlanner {
    private TransientResourcePlanner() {}

    public static Plan plan(VersionedRenderGraphCompiler.CompiledGraph graph) {
        Objects.requireNonNull(graph, "graph");
        Map<String, RenderResourceDescriptor> descriptors = new HashMap<>();
        for (var descriptor : graph.resources()) {
            if (descriptors.putIfAbsent(descriptor.id(), descriptor) != null) {
                throw new IllegalArgumentException("Duplicate resource descriptor: " + descriptor.id());
            }
        }

        Map<VersionedRenderGraph.ResourceVersion, MutableInterval> intervals = new HashMap<>();
        List<VersionedRenderGraph.Pass> passes = graph.orderedPasses();
        for (int passIndex = 0; passIndex < passes.size(); passIndex++) {
            var pass = passes.get(passIndex);
            for (var input : pass.inputs()) {
                var descriptor = requireDescriptor(descriptors, input.resource());
                if (descriptor.ownership() == RenderResourceDescriptor.Ownership.TRANSIENT) {
                    MutableInterval interval = intervals.get(input.resource());
                    if (interval == null) {
                        throw new IllegalArgumentException("Transient input has no producer: " + input.resource());
                    }
                    interval.lastUse = Math.max(interval.lastUse, passIndex);
                }
            }
            for (var output : pass.outputs()) {
                var descriptor = requireDescriptor(descriptors, output.resource());
                if (descriptor.ownership() == RenderResourceDescriptor.Ownership.TRANSIENT) {
                    if (intervals.putIfAbsent(output.resource(),
                            new MutableInterval(passIndex, passIndex)) != null) {
                        throw new IllegalArgumentException("Transient version has multiple producers: "
                                + output.resource());
                    }
                }
            }
        }

        List<LiveInterval> live = intervals.entrySet().stream()
                .map(entry -> new LiveInterval(entry.getKey(), entry.getValue().firstUse,
                        entry.getValue().lastUse, requireDescriptor(descriptors, entry.getKey())))
                .sorted(Comparator.comparingInt(LiveInterval::firstUse)
                        .thenComparing(interval -> interval.resource().resourceId())
                        .thenComparingInt(interval -> interval.resource().version()))
                .toList();

        List<MutableAllocation> allocations = new ArrayList<>();
        Map<VersionedRenderGraph.ResourceVersion, Integer> assignments = new LinkedHashMap<>();
        for (LiveInterval interval : live) {
            MutableAllocation selected = null;
            for (MutableAllocation allocation : allocations) {
                if (allocation.lastUse < interval.firstUse()
                        && allocation.compatibility.equals(Compatibility.of(interval.descriptor()))) {
                    if (selected == null || allocation.id < selected.id) selected = allocation;
                }
            }
            if (selected == null) {
                selected = new MutableAllocation(allocations.size(), Compatibility.of(interval.descriptor()));
                allocations.add(selected);
            }
            selected.lastUse = interval.lastUse();
            selected.resources.add(interval.resource());
            assignments.put(interval.resource(), selected.id);
        }

        List<Allocation> immutableAllocations = allocations.stream()
                .map(allocation -> new Allocation(allocation.id, allocation.resources))
                .toList();
        return new Plan(live, assignments, immutableAllocations);
    }

    private static RenderResourceDescriptor requireDescriptor(
            Map<String, RenderResourceDescriptor> descriptors,
            VersionedRenderGraph.ResourceVersion resource) {
        RenderResourceDescriptor descriptor = descriptors.get(resource.resourceId());
        if (descriptor == null) {
            throw new IllegalArgumentException("Missing descriptor for " + resource);
        }
        return descriptor;
    }

    private static final class MutableInterval {
        private final int firstUse;
        private int lastUse;
        private MutableInterval(int firstUse, int lastUse) {
            this.firstUse = firstUse;
            this.lastUse = lastUse;
        }
    }

    private static final class MutableAllocation {
        private final int id;
        private final Compatibility compatibility;
        private int lastUse = -1;
        private final List<VersionedRenderGraph.ResourceVersion> resources = new ArrayList<>();
        private MutableAllocation(int id, Compatibility compatibility) {
            this.id = id;
            this.compatibility = compatibility;
        }
    }

    private record Compatibility(RenderResourceDescriptor.Format format, int width, int height,
                                 int samples, java.util.Set<RenderResourceDescriptor.Usage> usages) {
        private static Compatibility of(RenderResourceDescriptor descriptor) {
            return new Compatibility(descriptor.format(), descriptor.width(), descriptor.height(),
                    descriptor.samples(), descriptor.usages());
        }
    }

    public record LiveInterval(VersionedRenderGraph.ResourceVersion resource,
                               int firstUse, int lastUse,
                               RenderResourceDescriptor descriptor) {
        public LiveInterval {
            Objects.requireNonNull(resource, "resource");
            Objects.requireNonNull(descriptor, "descriptor");
            if (firstUse < 0 || lastUse < firstUse) {
                throw new IllegalArgumentException("Invalid live interval");
            }
        }
    }

    public record Allocation(int id, List<VersionedRenderGraph.ResourceVersion> resources) {
        public Allocation {
            if (id < 0) throw new IllegalArgumentException("Allocation id cannot be negative");
            resources = List.copyOf(resources);
            if (resources.isEmpty()) throw new IllegalArgumentException("Allocation must contain a resource");
        }
    }

    public record Plan(List<LiveInterval> intervals,
                       Map<VersionedRenderGraph.ResourceVersion, Integer> allocationByResource,
                       List<Allocation> allocations) {
        public Plan {
            intervals = List.copyOf(intervals);
            allocationByResource = Map.copyOf(allocationByResource);
            allocations = List.copyOf(allocations);
        }

        public int allocationCount() { return allocations.size(); }
    }
}
