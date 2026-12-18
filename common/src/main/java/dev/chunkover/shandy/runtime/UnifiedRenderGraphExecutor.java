package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.BufferResourceDescriptor;
import dev.chunkover.shandy.api.RenderResourceDescriptor;
import dev.chunkover.shandy.api.UnifiedRenderGraphCompiler;
import dev.chunkover.shandy.api.VersionedBufferGraph;
import dev.chunkover.shandy.api.VersionedRenderGraph;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Executes mixed texture/buffer passes in one shared dependency schedule and lease scope. */
public final class UnifiedRenderGraphExecutor {
    private UnifiedRenderGraphExecutor() {}

    public static ExecutionScope executeScoped(
            UnifiedRenderGraphCompiler.CompiledGraph graph,
            RenderGraphRuntime.AllocatedGraph<Object> textureAllocations,
            BufferGraphRuntime.AllocatedGraph bufferAllocations,
            TextureResolver textures,
            BufferResolver buffers,
            PassExecutor executor) {
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(textures, "textures");
        Objects.requireNonNull(buffers, "buffers");
        Objects.requireNonNull(executor, "executor");

        Map<String, RenderResourceDescriptor> textureDescriptors = new LinkedHashMap<>();
        graph.textures().resources().forEach(d -> textureDescriptors.put(d.id(), d));
        Map<String, BufferResourceDescriptor> bufferDescriptors = new LinkedHashMap<>();
        graph.buffers().resources().forEach(d -> bufferDescriptors.put(d.id(), d));

        List<ResourceLease<Object>> leases = new ArrayList<>();
        int executed = 0;
        try {
            for (var pass : graph.orderedPasses()) {
                Map<String, BoundTexture> textureInputs = new LinkedHashMap<>();
                Map<String, BoundTexture> textureOutputs = new LinkedHashMap<>();
                Map<String, BoundBuffer> bufferInputs = new LinkedHashMap<>();
                Map<String, BoundBuffer> bufferOutputs = new LinkedHashMap<>();

                if (pass.texturePass().isPresent()) {
                    var typed = pass.texturePass().get();
                    for (var slot : typed.inputs()) {
                        var bound = acquireTexture(slot.resource(), textureDescriptors,
                                textureAllocations, textures, leases);
                        textureInputs.put(slot.name(), bound);
                    }
                    for (var slot : typed.outputs()) {
                        var bound = acquireTexture(slot.resource(), textureDescriptors,
                                textureAllocations, textures, leases);
                        textureOutputs.put(slot.name(), bound);
                    }
                }
                if (pass.bufferPass().isPresent()) {
                    var typed = pass.bufferPass().get();
                    for (var slot : typed.inputs()) {
                        var bound = acquireBuffer(slot.resource(), bufferDescriptors,
                                bufferAllocations, buffers, leases);
                        bufferInputs.put(slot.name(), bound);
                    }
                    for (var slot : typed.outputs()) {
                        var bound = acquireBuffer(slot.resource(), bufferDescriptors,
                                bufferAllocations, buffers, leases);
                        bufferOutputs.put(slot.name(), bound);
                    }
                }
                executor.execute(new PassContext(pass, textureInputs, textureOutputs,
                        bufferInputs, bufferOutputs));
                executed++;
            }
            return new ExecutionScope(new ExecutionResult(executed), leases);
        } catch (RuntimeException | Error failure) {
            closeLeases(leases, failure);
            throw failure;
        }
    }

    /**
     * Records a whole-buffer or explicitly ranged copy for a standalone
     * TRANSFER pass. Without a declared region, source and destination sizes
     * must match and the entire resource is copied. Backend buffer access
     * implementations decide how the copy is appended to the active batch.
     */
    public static void recordBufferTransfer(PassContext context) {
        Objects.requireNonNull(context, "context");
        if (context.pass().texturePass().isPresent()
                || context.pass().bufferPass().isEmpty()
                || context.pass().bufferPass().get().kind() != VersionedBufferGraph.PassKind.TRANSFER) {
            throw new IllegalArgumentException("Expected a standalone buffer TRANSFER pass");
        }
        var pass = context.pass().bufferPass().orElseThrow();
        if (pass.inputs().size() != 1 || pass.outputs().size() != 1) {
            throw new IllegalArgumentException("Buffer transfer currently requires exactly one input and one output");
        }
        var input = pass.inputs().getFirst();
        var output = pass.outputs().getFirst();
        if (input.access() != VersionedBufferGraph.ReadAccess.COPY_SOURCE
                || output.access() != VersionedBufferGraph.WriteAccess.COPY_DESTINATION) {
            throw new IllegalArgumentException("Buffer transfer requires COPY_SOURCE and COPY_DESTINATION slots");
        }
        var source = context.bufferInput(input.name());
        var destination = context.bufferOutput(output.name());
        long sourceOffset = 0;
        long destinationOffset = 0;
        long length;
        if (pass.transferRegion().isPresent()) {
            var region = pass.transferRegion().get();
            sourceOffset = region.sourceOffset();
            destinationOffset = region.destinationOffset();
            length = region.length();
        } else {
            length = source.descriptor().byteSize();
            if (length != destination.descriptor().byteSize()) {
                throw new IllegalArgumentException(
                        "Whole-buffer transfer requires equal source and destination sizes");
            }
        }
        source.access().copyTo(sourceOffset, destination.access(), destinationOffset, length);
    }

    private static BoundTexture acquireTexture(VersionedRenderGraph.ResourceVersion version,
            Map<String, RenderResourceDescriptor> descriptors,
            RenderGraphRuntime.AllocatedGraph<Object> allocations,
            TextureResolver resolver, List<ResourceLease<Object>> leases) {
        var descriptor = descriptors.get(version.resourceId());
        if (descriptor == null) throw new IllegalArgumentException("Unknown texture resource: " + version);
        ResourceLease<Object> lease = acquireTextureLease(version, descriptor, allocations, resolver);
        leases.add(lease);
        return new BoundTexture(version, descriptor, lease,
                () -> acquireTextureLease(version, descriptor, allocations, resolver));
    }

    private static BoundBuffer acquireBuffer(VersionedBufferGraph.BufferVersion version,
            Map<String, BufferResourceDescriptor> descriptors,
            BufferGraphRuntime.AllocatedGraph allocations,
            BufferResolver resolver, List<ResourceLease<Object>> leases) {
        var descriptor = descriptors.get(version.resourceId());
        if (descriptor == null) throw new IllegalArgumentException("Unknown buffer resource: " + version);
        ResourceLease<Object> lease = acquireBufferLease(version, descriptor, allocations, resolver);
        leases.add(lease);
        return new BoundBuffer(version, descriptor, lease,
                () -> acquireBufferLease(version, descriptor, allocations, resolver));
    }

    private static ResourceLease<Object> acquireTextureLease(VersionedRenderGraph.ResourceVersion version,
            RenderResourceDescriptor descriptor, RenderGraphRuntime.AllocatedGraph<Object> allocations,
            TextureResolver resolver) {
        if (descriptor.ownership() == RenderResourceDescriptor.Ownership.TRANSIENT) {
            if (allocations == null) throw new IllegalStateException("Texture transient allocations missing: " + version);
            return allocations.acquire(version);
        }
        return Objects.requireNonNull(resolver.acquire(version, descriptor), "Texture resolver returned null");
    }

    private static ResourceLease<Object> acquireBufferLease(VersionedBufferGraph.BufferVersion version,
            BufferResourceDescriptor descriptor, BufferGraphRuntime.AllocatedGraph allocations,
            BufferResolver resolver) {
        if (descriptor.lifetime() == BufferResourceDescriptor.Lifetime.TRANSIENT) {
            if (allocations == null) throw new IllegalStateException("Buffer transient allocations missing: " + version);
            return allocations.acquire(version);
        }
        return Objects.requireNonNull(resolver.acquire(version, descriptor), "Buffer resolver returned null");
    }
    private static void closeLeases(List<ResourceLease<Object>> leases, Throwable primary) {
        RuntimeException cleanup = null;
        for (int i = leases.size() - 1; i >= 0; i--) {
            try { leases.get(i).close(); }
            catch (RuntimeException | Error failure) {
                if (primary != null) primary.addSuppressed(failure);
                else {
                    if (cleanup == null) cleanup = new IllegalStateException("Failed to release unified graph leases");
                    cleanup.addSuppressed(failure);
                }
            }
        }
        if (cleanup != null) throw cleanup;
    }

    @FunctionalInterface public interface TextureResolver {
        ResourceLease<Object> acquire(VersionedRenderGraph.ResourceVersion version,
                                      RenderResourceDescriptor descriptor);
    }
    @FunctionalInterface public interface BufferResolver {
        ResourceLease<Object> acquire(VersionedBufferGraph.BufferVersion version,
                                      BufferResourceDescriptor descriptor);
    }
    @FunctionalInterface public interface PassExecutor { void execute(PassContext context); }

    public static final class PassContext {
        private final UnifiedRenderGraphCompiler.Pass pass;
        private final Map<String, BoundTexture> textureInputs, textureOutputs;
        private final Map<String, BoundBuffer> bufferInputs, bufferOutputs;
        private PassContext(UnifiedRenderGraphCompiler.Pass pass, Map<String, BoundTexture> ti,
                Map<String, BoundTexture> to, Map<String, BoundBuffer> bi, Map<String, BoundBuffer> bo) {
            this.pass = pass;
            textureInputs = Map.copyOf(ti); textureOutputs = Map.copyOf(to);
            bufferInputs = Map.copyOf(bi); bufferOutputs = Map.copyOf(bo);
        }
        public UnifiedRenderGraphCompiler.Pass pass() { return pass; }
        public Map<String, BoundTexture> textureInputs() { return textureInputs; }
        public Map<String, BoundTexture> textureOutputs() { return textureOutputs; }
        public Map<String, BoundBuffer> bufferInputs() { return bufferInputs; }
        public Map<String, BoundBuffer> bufferOutputs() { return bufferOutputs; }
        public BoundTexture textureInput(String name) { return require(textureInputs, name); }
        public BoundTexture textureOutput(String name) { return require(textureOutputs, name); }
        public BoundBuffer bufferInput(String name) { return require(bufferInputs, name); }
        public BoundBuffer bufferOutput(String name) { return require(bufferOutputs, name); }
        private static <T> T require(Map<String,T> map, String name) {
            T value = map.get(Objects.requireNonNull(name, "name"));
            if (value == null) throw new IllegalArgumentException("Unknown graph slot: " + name);
            return value;
        }
    }

    public static final class BoundTexture {
        private final VersionedRenderGraph.ResourceVersion version;
        private final RenderResourceDescriptor descriptor;
        private final ResourceLease<Object> lease;
        private final java.util.function.Supplier<ResourceLease<Object>> leaseFactory;
        private BoundTexture(VersionedRenderGraph.ResourceVersion v, RenderResourceDescriptor d,
                ResourceLease<Object> l, java.util.function.Supplier<ResourceLease<Object>> leaseFactory) {
            version=v; descriptor=d; lease=l; this.leaseFactory=leaseFactory;
        }
        public VersionedRenderGraph.ResourceVersion version() { return version; }
        public RenderResourceDescriptor descriptor() { return descriptor; }
        public Object value() { return lease.value(); }
        /** Acquires an independent lease suitable for retaining a descriptor through GPU completion. */
        public ResourceLease<Object> retainLease() {
            lease.value();
            return Objects.requireNonNull(leaseFactory.get(), "Texture lease factory returned null");
        }
        /** Returns the native texture view, unwrapping backend-owned texture resources. */
        public Object view() {
            Object resource = lease.value();
            return resource instanceof TextureResourceAccess access ? access.view() : resource;
        }
    }
    public static final class BoundBuffer {
        private final VersionedBufferGraph.BufferVersion version;
        private final BufferResourceDescriptor descriptor;
        private final ResourceLease<Object> lease;
        private final java.util.function.Supplier<ResourceLease<Object>> leaseFactory;
        private BoundBuffer(VersionedBufferGraph.BufferVersion v, BufferResourceDescriptor d,
                ResourceLease<Object> l, java.util.function.Supplier<ResourceLease<Object>> leaseFactory) {
            version=v; descriptor=d; lease=l; this.leaseFactory=leaseFactory;
        }
        public VersionedBufferGraph.BufferVersion version() { return version; }
        public BufferResourceDescriptor descriptor() { return descriptor; }
        public Object value() { return lease.value(); }
        /** Acquires an independent lease suitable for retaining a descriptor through GPU completion. */
        public ResourceLease<Object> retainLease() {
            lease.value();
            return Objects.requireNonNull(leaseFactory.get(), "Buffer lease factory returned null");
        }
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
            this.result=result; this.leases=List.copyOf(leases);
        }
        public ExecutionResult result() {
            if (closed) throw new IllegalStateException("Unified graph scope is closed");
            return result;
        }
        /**
         * Transfers all graph-resource leases out of this scope so a native
         * backend can retire them after GPU completion. The returned action
         * is idempotent and must be invoked exactly once by the backend's
         * submission-retirement mechanism, or immediately if submission fails.
         */
        public Runnable detachLeaseRelease() {
            if (closed) throw new IllegalStateException("Unified graph scope is closed");
            closed = true;
            java.util.concurrent.atomic.AtomicBoolean released = new java.util.concurrent.atomic.AtomicBoolean();
            return () -> {
                if (released.compareAndSet(false, true)) closeLeases(leases, null);
            };
        }
        @Override public void close() {
            if (closed) return;
            closed=true;
            closeLeases(leases, null);
        }
    }
    public record ExecutionResult(int executedPasses) {
        public ExecutionResult {
            if (executedPasses < 0) throw new IllegalArgumentException("Pass count cannot be negative");
        }
    }
}
