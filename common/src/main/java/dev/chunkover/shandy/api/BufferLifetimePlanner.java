package dev.chunkover.shandy.api;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Computes deterministic transient buffer live intervals and compatible alias slots. */
public final class BufferLifetimePlanner {
    private BufferLifetimePlanner() {}

    public static Plan plan(VersionedBufferGraphCompiler.CompiledGraph graph) {
        Objects.requireNonNull(graph, "graph");
        Map<String, BufferResourceDescriptor> descriptors = new LinkedHashMap<>();
        graph.resources().forEach(d -> descriptors.put(d.id(), d));
        Map<VersionedBufferGraph.BufferVersion, Integer> first = new LinkedHashMap<>();
        Map<VersionedBufferGraph.BufferVersion, Integer> last = new LinkedHashMap<>();
        for (int i = 0; i < graph.orderedPasses().size(); i++) {
            var pass = graph.orderedPasses().get(i);
            for (var output : pass.outputs()) {
                if (descriptors.get(output.resource().resourceId()).lifetime()
                        == BufferResourceDescriptor.Lifetime.TRANSIENT) {
                    first.putIfAbsent(output.resource(), i);
                    last.putIfAbsent(output.resource(), i);
                }
            }
            for (var input : pass.inputs()) {
                if (descriptors.get(input.resource().resourceId()).lifetime()
                        == BufferResourceDescriptor.Lifetime.TRANSIENT) {
                    first.putIfAbsent(input.resource(), i);
                    last.put(input.resource(), i);
                }
            }
        }
        List<LiveInterval> intervals = new ArrayList<>();
        first.forEach((version, start) -> {
            var descriptor = descriptors.get(version.resourceId());
            intervals.add(new LiveInterval(version, start, last.get(version), descriptor));
        });
        intervals.sort(Comparator.comparingInt(LiveInterval::firstUse)
                .thenComparing(i -> i.version().resourceId()).thenComparingInt(i -> i.version().version()));

        List<List<LiveInterval>> slots = new ArrayList<>();
        Map<VersionedBufferGraph.BufferVersion, Integer> assignments = new LinkedHashMap<>();
        for (var interval : intervals) {
            int selected = -1;
            for (int i = 0; i < slots.size(); i++) {
                var previous = slots.get(i).get(slots.get(i).size() - 1);
                if (previous.lastUse() < interval.firstUse() && compatible(previous.descriptor(), interval.descriptor())) {
                    selected = i;
                    break;
                }
            }
            if (selected < 0) {
                selected = slots.size();
                slots.add(new ArrayList<>());
            }
            slots.get(selected).add(interval);
            assignments.put(interval.version(), selected);
        }
        List<AllocationSlot> allocations = new ArrayList<>();
        for (int i = 0; i < slots.size(); i++) allocations.add(new AllocationSlot(i, slots.get(i)));
        return new Plan(intervals, assignments, allocations);
    }

    private static boolean compatible(BufferResourceDescriptor a, BufferResourceDescriptor b) {
        return a.byteSize() == b.byteSize() && a.alignment() == b.alignment() && a.usages().equals(b.usages());
    }

    public record LiveInterval(VersionedBufferGraph.BufferVersion version, int firstUse, int lastUse,
                               BufferResourceDescriptor descriptor) {
        public LiveInterval {
            Objects.requireNonNull(version, "version");
            Objects.requireNonNull(descriptor, "descriptor");
            if (firstUse < 0 || lastUse < firstUse) throw new IllegalArgumentException("Invalid buffer live interval");
        }
    }

    public record AllocationSlot(int index, List<LiveInterval> occupants) {
        public AllocationSlot {
            if (index < 0) throw new IllegalArgumentException("Allocation index cannot be negative");
            occupants = List.copyOf(occupants);
            if (occupants.isEmpty()) throw new IllegalArgumentException("Allocation slot cannot be empty");
        }
    }

    public record Plan(List<LiveInterval> intervals,
                       Map<VersionedBufferGraph.BufferVersion, Integer> assignments,
                       List<AllocationSlot> allocations) {
        public Plan {
            intervals = List.copyOf(intervals);
            assignments = Map.copyOf(assignments);
            allocations = List.copyOf(allocations);
        }
    }
}
