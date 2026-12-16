package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.BufferLifetimePlanner;
import dev.chunkover.shandy.api.BufferResourceDescriptor;
import dev.chunkover.shandy.api.VersionedBufferGraph;
import dev.chunkover.shandy.api.VersionedBufferGraphCompiler;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/** Common preparation and transient allocation lifecycle for typed buffer graphs. */
public final class BufferGraphRuntime {
    private BufferGraphRuntime() {}

    public static PreparedGraph prepare(VersionedBufferGraph graph) {
        return prepareCompiled(VersionedBufferGraphCompiler.compile(Objects.requireNonNull(graph, "graph")));
    }

    /** Prepares an already validated buffer graph using the supplied pass order. */
    public static PreparedGraph prepareCompiled(VersionedBufferGraphCompiler.CompiledGraph compiled) {
        Objects.requireNonNull(compiled, "compiled");
        return new PreparedGraph(compiled, BufferLifetimePlanner.plan(compiled));
    }

    public static final class PreparedGraph {
        private final VersionedBufferGraphCompiler.CompiledGraph compiled;
        private final BufferLifetimePlanner.Plan plan;

        private PreparedGraph(VersionedBufferGraphCompiler.CompiledGraph compiled,
                              BufferLifetimePlanner.Plan plan) {
            this.compiled = compiled;
            this.plan = plan;
        }

        public VersionedBufferGraphCompiler.CompiledGraph compiled() { return compiled; }
        public BufferLifetimePlanner.Plan allocationPlan() { return plan; }

        public Set<RenderCapability> requiredCapabilities() {
            EnumSet<RenderCapability> required = EnumSet.noneOf(RenderCapability.class);
            if (!compiled.resources().isEmpty() || !compiled.orderedPasses().isEmpty()) {
                required.add(RenderCapability.BUFFER_RESOURCES);
            }
            if (compiled.orderedPasses().stream().anyMatch(
                    pass -> pass.kind() == VersionedBufferGraph.PassKind.COMPUTE)
                    || compiled.resources().stream().anyMatch(d ->
                            d.usages().contains(BufferResourceDescriptor.Usage.STORAGE))) {
                required.add(RenderCapability.STORAGE_RESOURCES);
            }
            if (compiled.orderedPasses().stream().anyMatch(
                    pass -> pass.kind() == VersionedBufferGraph.PassKind.COMPUTE)) {
                required.add(RenderCapability.COMPUTE_PASSES);
            }
            return Set.copyOf(required);
        }

        /** Allocates each transient physical alias slot once through the owning backend. */
        public AllocatedGraph allocate(RenderBackend backend,
                BufferResourceAllocator.ResourceFactory<Object> factory) {
            Objects.requireNonNull(backend, "backend");
            Objects.requireNonNull(factory, "factory");
            Set<RenderCapability> required = requiredCapabilities();
            if (!backend.capabilities().supportsAll(required)) {
                EnumSet<RenderCapability> missing = EnumSet.noneOf(RenderCapability.class);
                missing.addAll(required);
                missing.removeAll(backend.capabilities().supported());
                throw new UnsupportedOperationException("Backend lacks buffer graph capabilities: " + missing);
            }

            Map<Integer, BufferResourceAllocator.Allocation<Object>> allocations = new LinkedHashMap<>();
            Map<VersionedBufferGraph.BufferVersion, Integer> assignments = plan.assignments();
            String allocationNamespace = "shandy:buffer-graph/" + UUID.randomUUID();
            try {
                for (var slot : plan.allocations()) {
                    BufferResourceDescriptor template = slot.occupants().get(0).descriptor();
                    BufferResourceDescriptor physical = new BufferResourceDescriptor(
                            allocationNamespace + "/slot-" + slot.index(),
                            template.byteSize(), template.alignment(), template.usages(),
                            BufferResourceDescriptor.Lifetime.TRANSIENT);
                    allocations.put(slot.index(), backend.allocateBufferResource(physical, factory));
                }
                return new AllocatedGraph(compiled, assignments, allocations);
            } catch (RuntimeException | Error allocationFailure) {
                List<BufferResourceAllocator.Allocation<Object>> created =
                        new ArrayList<>(allocations.values());
                for (int i = created.size() - 1; i >= 0; i--) {
                    try {
                        created.get(i).close();
                    } catch (RuntimeException | Error cleanupFailure) {
                        allocationFailure.addSuppressed(cleanupFailure);
                    }
                }
                throw allocationFailure;
            }
        }
    }

    /** Owns transient buffer allocations and maps logical SSA versions to physical slots. */
    public static final class AllocatedGraph implements AutoCloseable {
        private final VersionedBufferGraphCompiler.CompiledGraph compiled;
        private final Map<VersionedBufferGraph.BufferVersion, Integer> assignments;
        private final Map<Integer, BufferResourceAllocator.Allocation<Object>> allocations;
        private final AtomicBoolean closed = new AtomicBoolean();

        private AllocatedGraph(VersionedBufferGraphCompiler.CompiledGraph compiled,
                Map<VersionedBufferGraph.BufferVersion, Integer> assignments,
                Map<Integer, BufferResourceAllocator.Allocation<Object>> allocations) {
            this.compiled = compiled;
            this.assignments = Map.copyOf(assignments);
            this.allocations = Map.copyOf(allocations);
        }

        public VersionedBufferGraphCompiler.CompiledGraph compiled() {
            ensureOpen();
            return compiled;
        }

        public ResourceLease<Object> acquire(VersionedBufferGraph.BufferVersion version) {
            ensureOpen();
            Integer slot = assignments.get(Objects.requireNonNull(version, "version"));
            if (slot == null) throw new IllegalArgumentException("Buffer version is not transiently allocated: " + version);
            return allocations.get(slot).acquire();
        }

        public BufferGraphExecutor.ExecutionScope executeScoped(
                BufferGraphExecutor.ResourceResolver externalResources,
                BufferGraphExecutor.PassExecutor passExecutor) {
            ensureOpen();
            return BufferGraphExecutor.executeScoped(compiled, this, externalResources, passExecutor);
        }

        public int physicalAllocationCount() {
            ensureOpen();
            return allocations.size();
        }

        private void ensureOpen() {
            if (closed.get()) throw new IllegalStateException("Allocated buffer graph is closed");
        }

        @Override
        public void close() {
            if (!closed.compareAndSet(false, true)) return;
            List<BufferResourceAllocator.Allocation<Object>> owned = new ArrayList<>(allocations.values());
            RuntimeException failure = null;
            Error fatalFailure = null;
            for (int i = owned.size() - 1; i >= 0; i--) {
                try {
                    owned.get(i).close();
                } catch (RuntimeException closeFailure) {
                    if (failure == null) failure = new IllegalStateException("Failed to retire buffer graph allocations");
                    failure.addSuppressed(closeFailure);
                } catch (Error closeFailure) {
                    if (fatalFailure == null) fatalFailure = closeFailure;
                    else fatalFailure.addSuppressed(closeFailure);
                }
            }
            if (fatalFailure != null) {
                if (failure != null) fatalFailure.addSuppressed(failure);
                throw fatalFailure;
            }
            if (failure != null) throw failure;
        }
    }
}
