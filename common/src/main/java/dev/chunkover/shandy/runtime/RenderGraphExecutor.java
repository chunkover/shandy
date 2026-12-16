package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.RenderResourceDescriptor;
import dev.chunkover.shandy.api.VersionedRenderGraph;
import dev.chunkover.shandy.api.VersionedRenderGraphCompiler;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Executes a compiled versioned graph in its deterministic pass order.
 *
 * <p>The executor owns only the per-pass resource leases. Transient resources
 * are resolved through the graph's {@link TransientResourceAllocator.AllocationSet};
 * imported, persistent, history, and exported resources are supplied by the
 * caller. The pass callback records or performs the backend-specific work.</p>
 */
public final class RenderGraphExecutor {
    private RenderGraphExecutor() {}

    public static <T> ExecutionResult execute(
            VersionedRenderGraphCompiler.CompiledGraph graph,
            TransientResourceAllocator.AllocationSet<T> transientAllocations,
            ResourceResolver<T> externalResources,
            PassExecutor<T> passExecutor
    ) {
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(externalResources, "externalResources");
        Objects.requireNonNull(passExecutor, "passExecutor");

        Map<String, RenderResourceDescriptor> descriptors = new LinkedHashMap<>();
        for (var descriptor : graph.resources()) {
            if (descriptors.putIfAbsent(descriptor.id(), descriptor) != null) {
                throw new IllegalArgumentException("Duplicate resource descriptor: " + descriptor.id());
            }
        }

        int executed = 0;
        for (var pass : graph.orderedPasses()) {
            Map<String, BoundResource<T>> inputs = new LinkedHashMap<>();
            Map<String, BoundResource<T>> outputs = new LinkedHashMap<>();
            List<ResourceLease<T>> leases = new ArrayList<>();
            try {
                for (var input : pass.inputs()) {
                    BoundResource<T> bound = acquire(input.resource(), descriptors,
                            transientAllocations, externalResources, leases);
                    inputs.put(input.name(), bound);
                }
                for (var output : pass.outputs()) {
                    BoundResource<T> bound = acquire(output.resource(), descriptors,
                            transientAllocations, externalResources, leases);
                    outputs.put(output.name(), bound);
                }
                passExecutor.execute(new PassContext<>(pass, inputs, outputs));
                executed++;
            } catch (RuntimeException | Error passFailure) {
                closeLeases(leases, passFailure);
                throw passFailure;
            }
            closeLeases(leases, null);
        }
        return new ExecutionResult(executed);
    }

    private static <T> BoundResource<T> acquire(
            VersionedRenderGraph.ResourceVersion version,
            Map<String, RenderResourceDescriptor> descriptors,
            TransientResourceAllocator.AllocationSet<T> transientAllocations,
            ResourceResolver<T> externalResources,
            List<ResourceLease<T>> leases
    ) {
        RenderResourceDescriptor descriptor = descriptors.get(version.resourceId());
        if (descriptor == null) {
            throw new IllegalArgumentException("Unknown graph resource: " + version.resourceId());
        }
        ResourceLease<T> lease;
        if (descriptor.ownership() == RenderResourceDescriptor.Ownership.TRANSIENT) {
            if (transientAllocations == null) {
                throw new IllegalStateException("Transient allocations were not supplied for " + version);
            }
            lease = transientAllocations.acquire(version);
        } else {
            lease = Objects.requireNonNull(externalResources.acquire(version, descriptor),
                    "External resource resolver returned null for " + version);
        }
        leases.add(lease);
        return new BoundResource<>(version, descriptor, lease);
    }

    private static <T> void closeLeases(List<ResourceLease<T>> leases, Throwable primaryFailure) {
        RuntimeException cleanupFailure = null;
        for (int index = leases.size() - 1; index >= 0; index--) {
            try {
                leases.get(index).close();
            } catch (RuntimeException closeFailure) {
                if (primaryFailure != null) {
                    primaryFailure.addSuppressed(closeFailure);
                } else {
                    if (cleanupFailure == null) {
                        cleanupFailure = new IllegalStateException("Failed to close graph pass resource leases");
                    }
                    cleanupFailure.addSuppressed(closeFailure);
                }
            }
        }
        if (cleanupFailure != null) throw cleanupFailure;
    }

    /** Resolves non-transient graph values, including imported and history resources. */
    @FunctionalInterface
    public interface ResourceResolver<T> {
        ResourceLease<T> acquire(VersionedRenderGraph.ResourceVersion version,
                                 RenderResourceDescriptor descriptor);
    }

    /** Backend-specific pass recording or execution hook. */
    @FunctionalInterface
    public interface PassExecutor<T> {
        void execute(PassContext<T> context);
    }

    /** Resources borrowed for the duration of one pass callback. */
    public static final class PassContext<T> {
        private final VersionedRenderGraph.Pass pass;
        private final Map<String, BoundResource<T>> inputs;
        private final Map<String, BoundResource<T>> outputs;

        private PassContext(VersionedRenderGraph.Pass pass,
                            Map<String, BoundResource<T>> inputs,
                            Map<String, BoundResource<T>> outputs) {
            this.pass = pass;
            this.inputs = Map.copyOf(inputs);
            this.outputs = Map.copyOf(outputs);
        }

        public VersionedRenderGraph.Pass pass() { return pass; }
        public Map<String, BoundResource<T>> inputs() { return inputs; }
        public Map<String, BoundResource<T>> outputs() { return outputs; }

        public BoundResource<T> input(String slot) {
            BoundResource<T> resource = inputs.get(Objects.requireNonNull(slot, "slot"));
            if (resource == null) throw new IllegalArgumentException("Unknown input slot: " + slot);
            return resource;
        }

        public BoundResource<T> output(String slot) {
            BoundResource<T> resource = outputs.get(Objects.requireNonNull(slot, "slot"));
            if (resource == null) throw new IllegalArgumentException("Unknown output slot: " + slot);
            return resource;
        }
    }

    /** A resource value borrowed under a pass-scoped lease. */
    public static final class BoundResource<T> {
        private final VersionedRenderGraph.ResourceVersion version;
        private final RenderResourceDescriptor descriptor;
        private final ResourceLease<T> lease;

        private BoundResource(VersionedRenderGraph.ResourceVersion version,
                              RenderResourceDescriptor descriptor, ResourceLease<T> lease) {
            this.version = version;
            this.descriptor = descriptor;
            this.lease = lease;
        }

        public VersionedRenderGraph.ResourceVersion version() { return version; }
        public RenderResourceDescriptor descriptor() { return descriptor; }
        public T value() { return lease.value(); }
    }

    public record ExecutionResult(int executedPasses) {
        public ExecutionResult {
            if (executedPasses < 0) throw new IllegalArgumentException("Pass count cannot be negative");
        }
    }
}
