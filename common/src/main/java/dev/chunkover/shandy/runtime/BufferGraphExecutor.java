package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.BufferResourceDescriptor;
import dev.chunkover.shandy.api.VersionedBufferGraph;
import dev.chunkover.shandy.api.VersionedBufferGraphCompiler;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Resolves typed buffer slots and retains their leases while graph work is recorded. */
public final class BufferGraphExecutor {
    private BufferGraphExecutor() {}

    public static ExecutionScope executeScoped(
            VersionedBufferGraphCompiler.CompiledGraph graph,
            BufferGraphRuntime.AllocatedGraph transientAllocations,
            ResourceResolver externalResources,
            PassExecutor passExecutor) {
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(externalResources, "externalResources");
        Objects.requireNonNull(passExecutor, "passExecutor");
        Map<String, BufferResourceDescriptor> descriptors = new LinkedHashMap<>();
        for (var descriptor : graph.resources()) {
            if (descriptors.putIfAbsent(descriptor.id(), descriptor) != null) {
                throw new IllegalArgumentException("Duplicate buffer descriptor: " + descriptor.id());
            }
        }
        List<ResourceLease<Object>> leases = new ArrayList<>();
        int executed = 0;
        try {
            for (var pass : graph.orderedPasses()) {
                Map<String, BoundBuffer> inputs = new LinkedHashMap<>();
                Map<String, BoundBuffer> outputs = new LinkedHashMap<>();
                for (var input : pass.inputs()) {
                    var bound = acquire(input.resource(), descriptors, transientAllocations,
                            externalResources, leases);
                    inputs.put(input.name(), bound);
                }
                for (var output : pass.outputs()) {
                    var bound = acquire(output.resource(), descriptors, transientAllocations,
                            externalResources, leases);
                    outputs.put(output.name(), bound);
                }
                passExecutor.execute(new PassContext(pass, inputs, outputs));
                executed++;
            }
            return new ExecutionScope(new ExecutionResult(executed), leases);
        } catch (RuntimeException | Error failure) {
            closeLeases(leases, failure);
            throw failure;
        }
    }

    private static BoundBuffer acquire(VersionedBufferGraph.BufferVersion version,
            Map<String, BufferResourceDescriptor> descriptors,
            BufferGraphRuntime.AllocatedGraph transientAllocations,
            ResourceResolver externalResources, List<ResourceLease<Object>> leases) {
        var descriptor = descriptors.get(version.resourceId());
        if (descriptor == null) throw new IllegalArgumentException("Unknown buffer graph resource: " + version);
        ResourceLease<Object> lease;
        if (descriptor.lifetime() == BufferResourceDescriptor.Lifetime.TRANSIENT) {
            if (transientAllocations == null) {
                throw new IllegalStateException("Transient buffer allocations were not supplied for " + version);
            }
            lease = transientAllocations.acquire(version);
        } else {
            lease = Objects.requireNonNull(externalResources.acquire(version, descriptor),
                    "External buffer resolver returned null for " + version);
        }
        leases.add(lease);
        return new BoundBuffer(version, descriptor, lease);
    }

    private static void closeLeases(List<ResourceLease<Object>> leases, Throwable primaryFailure) {
        RuntimeException cleanupFailure = null;
        for (int i = leases.size() - 1; i >= 0; i--) {
            try {
                leases.get(i).close();
            } catch (RuntimeException | Error closeFailure) {
                if (primaryFailure != null) primaryFailure.addSuppressed(closeFailure);
                else {
                    if (cleanupFailure == null) cleanupFailure =
                            new IllegalStateException("Failed to release buffer graph leases");
                    cleanupFailure.addSuppressed(closeFailure);
                }
            }
        }
        if (cleanupFailure != null) throw cleanupFailure;
    }

    @FunctionalInterface
    public interface ResourceResolver {
        ResourceLease<Object> acquire(VersionedBufferGraph.BufferVersion version,
                                      BufferResourceDescriptor descriptor);
    }

    @FunctionalInterface
    public interface PassExecutor {
        void execute(PassContext context);
    }

    public static final class PassContext {
        private final VersionedBufferGraph.Pass pass;
        private final Map<String, BoundBuffer> inputs;
        private final Map<String, BoundBuffer> outputs;

        private PassContext(VersionedBufferGraph.Pass pass,
                            Map<String, BoundBuffer> inputs, Map<String, BoundBuffer> outputs) {
            this.pass = pass;
            this.inputs = Map.copyOf(inputs);
            this.outputs = Map.copyOf(outputs);
        }

        public VersionedBufferGraph.Pass pass() { return pass; }
        public Map<String, BoundBuffer> inputs() { return inputs; }
        public Map<String, BoundBuffer> outputs() { return outputs; }
        public BoundBuffer input(String name) {
            var value = inputs.get(Objects.requireNonNull(name, "name"));
            if (value == null) throw new IllegalArgumentException("Unknown buffer input slot: " + name);
            return value;
        }
        public BoundBuffer output(String name) {
            var value = outputs.get(Objects.requireNonNull(name, "name"));
            if (value == null) throw new IllegalArgumentException("Unknown buffer output slot: " + name);
            return value;
        }
    }

    public static final class BoundBuffer {
        private final VersionedBufferGraph.BufferVersion version;
        private final BufferResourceDescriptor descriptor;
        private final ResourceLease<Object> lease;

        private BoundBuffer(VersionedBufferGraph.BufferVersion version,
                            BufferResourceDescriptor descriptor, ResourceLease<Object> lease) {
            this.version = version;
            this.descriptor = descriptor;
            this.lease = lease;
        }
        public VersionedBufferGraph.BufferVersion version() { return version; }
        public BufferResourceDescriptor descriptor() { return descriptor; }
        public Object value() { return lease.value(); }
        /** Returns the backend-neutral upload/copy interface when this binding is a Shandy GPU buffer. */
        public BufferResourceAccess access() {
            Object resource = lease.value();
            if (resource instanceof BufferResourceAccess access) return access;
            throw new IllegalStateException("Bound resource does not expose BufferResourceAccess");
        }
        /** Returns the opaque native GPU buffer handle when this backend exposes one. */
        public Object nativeBuffer() {
            Object resource = lease.value();
            if (resource instanceof NativeBufferResourceAccess access) return access.nativeBuffer();
            throw new UnsupportedOperationException("Backend does not expose a native buffer handle");
        }
    }

    public static final class ExecutionScope implements AutoCloseable {
        private final ExecutionResult result;
        private final List<ResourceLease<Object>> leases;
        private boolean closed;

        private ExecutionScope(ExecutionResult result, List<ResourceLease<Object>> leases) {
            this.result = result;
            this.leases = List.copyOf(leases);
        }

        public ExecutionResult result() {
            if (closed) throw new IllegalStateException("Buffer graph execution scope is closed");
            return result;
        }

        @Override public void close() {
            if (closed) return;
            closed = true;
            closeLeases(leases, null);
        }
    }

    public record ExecutionResult(int executedPasses) {
        public ExecutionResult {
            if (executedPasses < 0) throw new IllegalArgumentException("Pass count cannot be negative");
        }
    }
}
