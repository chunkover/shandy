package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.RenderResourceDescriptor;
import dev.chunkover.shandy.api.TransientResourcePlanner;
import dev.chunkover.shandy.api.VersionedRenderGraph;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Materializes a CPU transient-allocation plan through a backend-supplied
 * resource factory and the common lease-aware registry.
 *
 * <p>This class does not know how to create GPU textures. Fabric and NeoForge
 * provide the factory that creates and destroys their native allocations.
 * Every physical alias group is created once and represented by one registry
 * handle shared by its non-overlapping logical resource versions, plus
 * explicitly validated same-pass in-place SSA predecessor pairs.</p>
 */
public final class TransientResourceAllocator {
    private TransientResourceAllocator() {}

    public static <T> AllocationSet<T> allocate(
            TransientResourcePlanner.Plan plan,
            ResourceRegistry<T> registry,
            ResourceFactory<T> factory
    ) {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(factory, "factory");
        if (registry.isClosed()) {
            throw new IllegalStateException("Resource registry is closed");
        }

        Map<VersionedRenderGraph.ResourceVersion, TransientResourcePlanner.LiveInterval> intervals =
                validatePlan(plan);
        String allocationNamespace = "shandy:transient/" + UUID.randomUUID();
        Map<VersionedRenderGraph.ResourceVersion, ResourceHandle> handles = new HashMap<>();
        List<ResourceHandle> registered = new ArrayList<>();

        try {
            for (TransientResourcePlanner.Allocation allocation : plan.allocations()) {
                var first = allocation.resources().getFirst();
                var descriptor = intervals.get(first).descriptor();
                T resource = Objects.requireNonNull(factory.create(descriptor),
                        "Resource factory returned null for allocation " + allocation.id());
                ResourceHandle handle;
                try {
                    handle = registry.register(allocationNamespace + "/" + allocation.id(),
                            ResourceOwner.SHANDY, ResourceLifetime.TRANSIENT, resource,
                            () -> factory.destroy(resource));
                } catch (RuntimeException | Error registrationFailure) {
                    try {
                        factory.destroy(resource);
                    } catch (RuntimeException | Error destroyFailure) {
                        registrationFailure.addSuppressed(destroyFailure);
                    }
                    throw registrationFailure;
                }
                registered.add(handle);
                for (VersionedRenderGraph.ResourceVersion version : allocation.resources()) {
                    handles.put(version, handle);
                }
            }
            return new AllocationSet<>(registry, handles, registered);
        } catch (RuntimeException | Error failure) {
            for (int index = registered.size() - 1; index >= 0; index--) {
                try {
                    registry.unregister(registered.get(index));
                } catch (RuntimeException | Error cleanupFailure) {
                    failure.addSuppressed(cleanupFailure);
                }
            }
            throw failure;
        }
    }

    private static Map<VersionedRenderGraph.ResourceVersion, TransientResourcePlanner.LiveInterval>
            validatePlan(TransientResourcePlanner.Plan plan) {
        Map<VersionedRenderGraph.ResourceVersion, TransientResourcePlanner.LiveInterval> intervals =
                new HashMap<>();
        for (var interval : plan.intervals()) {
            if (interval.descriptor().ownership() != RenderResourceDescriptor.Ownership.TRANSIENT) {
                throw new IllegalArgumentException("Allocation plan contains a non-transient resource: "
                        + interval.resource());
            }
            if (intervals.putIfAbsent(interval.resource(), interval) != null) {
                throw new IllegalArgumentException("Duplicate live interval: " + interval.resource());
            }
        }

        for (var entry : plan.inPlacePredecessors().entrySet()) {
            var output = intervals.get(entry.getKey());
            var predecessor = intervals.get(entry.getValue());
            if (output == null || predecessor == null
                    || !entry.getKey().resourceId().equals(entry.getValue().resourceId())
                    || entry.getKey().version() != entry.getValue().version() + 1
                    || predecessor.lastUse() != output.firstUse()
                    || !compatible(predecessor.descriptor(), output.descriptor())
                    || !Objects.equals(plan.allocationByResource().get(entry.getKey()),
                            plan.allocationByResource().get(entry.getValue()))) {
                throw new IllegalArgumentException("Invalid in-place transient predecessor mapping: "
                        + entry.getValue() + " -> " + entry.getKey());
            }
        }

        Set<VersionedRenderGraph.ResourceVersion> assigned = new HashSet<>();
        Set<Integer> allocationIds = new HashSet<>();
        for (var allocation : plan.allocations()) {
            if (!allocationIds.add(allocation.id())) {
                throw new IllegalArgumentException("Duplicate physical allocation id: " + allocation.id());
            }
            var members = allocation.resources();
            if (members.isEmpty()) {
                throw new IllegalArgumentException("Allocation group must not be empty");
            }
            var representative = intervals.get(members.getFirst());
            if (representative == null) {
                throw new IllegalArgumentException("Allocation references a resource without a live interval: "
                        + members.getFirst());
            }
            var orderedMembers = members.stream()
                    .map(version -> {
                        var interval = intervals.get(version);
                        if (interval == null) {
                            throw new IllegalArgumentException(
                                    "Allocation references a resource without a live interval: " + version);
                        }
                        return interval;
                    })
                    .sorted(java.util.Comparator.comparingInt(TransientResourcePlanner.LiveInterval::firstUse)
                            .thenComparingInt(TransientResourcePlanner.LiveInterval::lastUse))
                    .toList();
            int previousLastUse = -1;
            TransientResourcePlanner.LiveInterval previousInterval = null;
            for (var interval : orderedMembers) {
                var version = interval.resource();
                if (!assigned.add(version)) {
                    throw new IllegalArgumentException("Resource version is assigned more than once: " + version);
                }
                if (!Objects.equals(plan.allocationByResource().get(version), allocation.id())) {
                    throw new IllegalArgumentException("Allocation index disagrees for " + version);
                }
                if (!compatible(representative.descriptor(), interval.descriptor())) {
                    throw new IllegalArgumentException("Incompatible resources share allocation "
                            + allocation.id() + ": " + version);
                }
                boolean validInPlaceOverlap = previousInterval != null
                        && interval.firstUse() == previousLastUse
                        && Objects.equals(plan.inPlacePredecessors().get(version), previousInterval.resource());
                if (interval.firstUse() <= previousLastUse && !validInPlaceOverlap) {
                    throw new IllegalArgumentException("Overlapping live intervals share allocation "
                            + allocation.id() + ": " + version);
                }
                previousLastUse = interval.lastUse();
                previousInterval = interval;
            }
        }
        if (!assigned.equals(intervals.keySet())
                || !plan.allocationByResource().keySet().equals(intervals.keySet())) {
            throw new IllegalArgumentException("Allocation plan does not cover exactly its live intervals");
        }
        return Map.copyOf(intervals);
    }

    private static boolean compatible(RenderResourceDescriptor first, RenderResourceDescriptor second) {
        return first.format() == second.format()
                && first.width() == second.width()
                && first.height() == second.height()
                && first.samples() == second.samples()
                && first.usages().equals(second.usages());
    }

    /** Backend-specific native allocation lifecycle. */
    public interface ResourceFactory<T> {
        T create(RenderResourceDescriptor descriptor);
        void destroy(T resource);
    }

    /**
     * Owns the handles created for one graph execution. Logical resource
     * versions in the same alias group resolve to the same physical allocation.
     */
    public static final class AllocationSet<T> implements AutoCloseable {
        private final ResourceRegistry<T> registry;
        private final Map<VersionedRenderGraph.ResourceVersion, ResourceHandle> handles;
        private final List<ResourceHandle> ownedHandles;
        private final AtomicBoolean closed = new AtomicBoolean();

        private AllocationSet(ResourceRegistry<T> registry,
                Map<VersionedRenderGraph.ResourceVersion, ResourceHandle> handles,
                List<ResourceHandle> ownedHandles) {
            this.registry = registry;
            this.handles = Map.copyOf(handles);
            this.ownedHandles = List.copyOf(ownedHandles);
        }

        public Set<VersionedRenderGraph.ResourceVersion> resources() {
            return handles.keySet();
        }

        public ResourceLease<T> acquire(VersionedRenderGraph.ResourceVersion version) {
            if (closed.get()) {
                throw new IllegalStateException("Transient allocation set is closed");
            }
            ResourceHandle handle = handles.get(Objects.requireNonNull(version, "version"));
            if (handle == null) {
                throw new IllegalArgumentException("Resource version is not part of this allocation set: " + version);
            }
            return registry.acquire(handle);
        }

        public int physicalAllocationCount() {
            return ownedHandles.size();
        }

        @Override
        public void close() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            RuntimeException failure = null;
            for (int index = ownedHandles.size() - 1; index >= 0; index--) {
                try {
                    if (!registry.isClosed()) {
                        registry.unregister(ownedHandles.get(index));
                    }
                } catch (RuntimeException exception) {
                    if (failure == null) {
                        failure = new IllegalStateException("Failed to release transient allocations");
                    }
                    failure.addSuppressed(exception);
                }
            }
            if (failure != null) {
                throw failure;
            }
        }
    }
}
