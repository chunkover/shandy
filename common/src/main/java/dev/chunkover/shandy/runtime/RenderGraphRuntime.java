package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.TransientResourcePlanner;
import dev.chunkover.shandy.api.VersionedRenderGraph;
import dev.chunkover.shandy.api.VersionedRenderGraphCompiler;
import java.util.Objects;
import java.util.Set;
import java.util.EnumSet;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Loader-independent orchestration for compiling, planning, allocating, and
 * executing a versioned render graph.
 *
 * <p>The platform supplies only native transient resource creation/destruction,
 * external resource resolution, and pass recording. Graph validation and
 * lifetime planning remain in common.</p>
 */
public final class RenderGraphRuntime {
    private RenderGraphRuntime() {}

    /** Validates a graph and computes its immutable transient allocation plan. */
    public static PreparedGraph prepare(VersionedRenderGraph graph) {
        Objects.requireNonNull(graph, "graph");
        return prepareCompiled(VersionedRenderGraphCompiler.compile(graph));
    }

    /** Prepares an already validated graph using the supplied pass order. */
    public static PreparedGraph prepareCompiled(VersionedRenderGraphCompiler.CompiledGraph compiled) {
        Objects.requireNonNull(compiled, "compiled");
        return new PreparedGraph(compiled, TransientResourcePlanner.plan(compiled));
    }

    public static Set<RenderCapability> requiredCapabilities(
            VersionedRenderGraphCompiler.CompiledGraph graph) {
        Objects.requireNonNull(graph, "graph");
        EnumSet<RenderCapability> required = EnumSet.noneOf(RenderCapability.class);
        if (graph.orderedPasses().stream().anyMatch(
                pass -> pass.kind() == VersionedRenderGraph.PassKind.COMPUTE)) {
            required.add(RenderCapability.COMPUTE_PASSES);
            required.add(RenderCapability.STORAGE_RESOURCES);
        }
        return Set.copyOf(required);
    }

    public static final class PreparedGraph {
        private final VersionedRenderGraphCompiler.CompiledGraph compiled;
        private final TransientResourcePlanner.Plan allocationPlan;

        private PreparedGraph(VersionedRenderGraphCompiler.CompiledGraph compiled,
                              TransientResourcePlanner.Plan allocationPlan) {
            this.compiled = compiled;
            this.allocationPlan = allocationPlan;
        }

        public VersionedRenderGraphCompiler.CompiledGraph compiled() { return compiled; }
        public TransientResourcePlanner.Plan allocationPlan() { return allocationPlan; }

        /** Capabilities required by the declared pass kinds and resource accesses. */
        public Set<RenderCapability> requiredCapabilities() {
            return RenderGraphRuntime.requiredCapabilities(compiled);
        }

        /** Materializes this graph's transient resources through a platform factory and registry. */
        public <T> AllocatedGraph<T> allocate(ResourceRegistry<T> registry,
                                               TransientResourceAllocator.ResourceFactory<T> factory) {
            TransientResourceAllocator.AllocationSet<T> allocations =
                    TransientResourceAllocator.allocate(allocationPlan, registry, factory);
            return new AllocatedGraph<>(compiled, allocations);
        }

        /**
         * Materializes resources through a ready loader backend. This is the
         * normal Fabric/NeoForge integration path; backend thread and lifecycle
         * checks are enforced by its implementation.
         */
        public AllocatedGraph<Object> allocate(RenderBackend backend,
                TransientResourceAllocator.ResourceFactory<Object> factory) {
            Objects.requireNonNull(backend, "backend");
            Set<RenderCapability> required = requiredCapabilities();
            if (!backend.capabilities().supportsAll(required)) {
                EnumSet<RenderCapability> missing = EnumSet.noneOf(RenderCapability.class);
                missing.addAll(required);
                missing.removeAll(backend.capabilities().supported());
                throw new UnsupportedOperationException("Render backend lacks graph capabilities: " + missing);
            }
            TransientResourceAllocator.AllocationSet<Object> allocations =
                    backend.allocateTransientResources(allocationPlan, factory);
            return new AllocatedGraph<>(compiled, allocations);
        }
    }

    /** Owns transient allocations for a prepared graph. */
    public static final class AllocatedGraph<T> implements AutoCloseable {
        private final VersionedRenderGraphCompiler.CompiledGraph compiled;
        private final TransientResourceAllocator.AllocationSet<T> allocations;
        private final AtomicBoolean closed = new AtomicBoolean();

        private AllocatedGraph(VersionedRenderGraphCompiler.CompiledGraph compiled,
                               TransientResourceAllocator.AllocationSet<T> allocations) {
            this.compiled = compiled;
            this.allocations = allocations;
        }

        public VersionedRenderGraphCompiler.CompiledGraph compiled() {
            ensureOpen();
            return compiled;
        }

        public int physicalAllocationCount() {
            ensureOpen();
            return allocations.physicalAllocationCount();
        }

        /** Acquires a transient texture version for a mixed graph execution. */
        public ResourceLease<T> acquire(VersionedRenderGraph.ResourceVersion version) {
            ensureOpen();
            return allocations.acquire(Objects.requireNonNull(version, "version"));
        }

        /**
         * Records all graph passes while retaining resource leases. The caller
         * must submit or discard recorded GPU commands before closing the
         * returned scope. The allocated graph itself remains reusable.
         */
        public ExecutionScope<T> executeScoped(
                RenderGraphExecutor.ResourceResolver<T> externalResources,
                RenderGraphExecutor.PassExecutor<T> passExecutor
        ) {
            ensureOpen();
            return new ExecutionScope<>(RenderGraphExecutor.executeScoped(
                    compiled, allocations, externalResources, passExecutor));
        }

        private void ensureOpen() {
            if (closed.get()) throw new IllegalStateException("Allocated render graph is closed");
        }

        /** Retires transient allocations; outstanding execution leases defer destruction. */
        @Override public void close() {
            if (closed.compareAndSet(false, true)) allocations.close();
        }
    }

    /** Keeps all graph resource leases alive until recorded work has been submitted or discarded. */
    public static final class ExecutionScope<T> implements AutoCloseable {
        private final RenderGraphExecutor.ExecutionScope<T> delegate;
        private final AtomicBoolean closed = new AtomicBoolean();

        private ExecutionScope(RenderGraphExecutor.ExecutionScope<T> delegate) {
            this.delegate = delegate;
        }

        public RenderGraphExecutor.ExecutionResult result() {
            if (closed.get()) throw new IllegalStateException("Graph execution scope is closed");
            return delegate.result();
        }

        @Override public void close() {
            if (closed.compareAndSet(false, true)) delegate.close();
        }
    }
}
