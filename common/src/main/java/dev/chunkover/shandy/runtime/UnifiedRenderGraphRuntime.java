package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.UnifiedRenderGraph;
import dev.chunkover.shandy.api.UnifiedRenderGraphCompiler;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** Prepares, allocates, and executes one graph spanning texture and buffer resources. */
public final class UnifiedRenderGraphRuntime {
    private UnifiedRenderGraphRuntime() {}

    public static PreparedGraph prepare(UnifiedRenderGraph graph) {
        Objects.requireNonNull(graph, "graph");
        var compiled = UnifiedRenderGraphCompiler.compile(graph);
        // Re-plan each resource domain using its projection of the merged
        // schedule. Independent typed schedules can otherwise alias resources
        // whose lifetimes overlap after cross-domain dependencies interleave.
        var orderedTextures = compiled.orderedPasses().stream()
                .flatMap(pass -> pass.texturePass().stream()).toList();
        var orderedBuffers = compiled.orderedPasses().stream()
                .flatMap(pass -> pass.bufferPass().stream()).toList();
        var textureCompiled = new dev.chunkover.shandy.api.VersionedRenderGraphCompiler.CompiledGraph(
                orderedTextures, compiled.textures().resources());
        var bufferCompiled = new dev.chunkover.shandy.api.VersionedBufferGraphCompiler.CompiledGraph(
                orderedBuffers, compiled.buffers().resources());
        var texturePrepared = RenderGraphRuntime.prepareCompiled(textureCompiled);
        var bufferPrepared = BufferGraphRuntime.prepareCompiled(bufferCompiled);
        var bufferBarriers = dev.chunkover.shandy.api.BufferBarrierPlanner.plan(bufferCompiled);
        var textureBarriers = dev.chunkover.shandy.api.TextureBarrierPlanner.plan(textureCompiled);
        return new PreparedGraph(compiled, texturePrepared, bufferPrepared, bufferBarriers, textureBarriers);
    }

    public static final class PreparedGraph {
        private final UnifiedRenderGraphCompiler.CompiledGraph compiled;
        private final RenderGraphRuntime.PreparedGraph textures;
        private final BufferGraphRuntime.PreparedGraph buffers;
        private final dev.chunkover.shandy.api.BufferBarrierPlanner.Plan bufferBarriers;
        private final dev.chunkover.shandy.api.TextureBarrierPlanner.Plan textureBarriers;

        private PreparedGraph(UnifiedRenderGraphCompiler.CompiledGraph compiled,
                RenderGraphRuntime.PreparedGraph textures, BufferGraphRuntime.PreparedGraph buffers,
                dev.chunkover.shandy.api.BufferBarrierPlanner.Plan bufferBarriers,
                dev.chunkover.shandy.api.TextureBarrierPlanner.Plan textureBarriers) {
            this.compiled = compiled;
            this.textures = textures;
            this.buffers = buffers;
            this.bufferBarriers = bufferBarriers;
            this.textureBarriers = textureBarriers;
        }

        public UnifiedRenderGraphCompiler.CompiledGraph compiled() { return compiled; }

        /** Transient texture allocation plan derived from the merged pass order. */
        public dev.chunkover.shandy.api.TransientResourcePlanner.Plan textureAllocationPlan() {
            return textures.allocationPlan();
        }

        /** Transient buffer allocation plan derived from the merged pass order. */
        public dev.chunkover.shandy.api.BufferLifetimePlanner.Plan bufferAllocationPlan() {
            return buffers.allocationPlan();
        }

        /** Buffer memory dependencies derived from the merged graph pass order. */
        public dev.chunkover.shandy.api.BufferBarrierPlanner.Plan bufferBarrierPlan() {
            return bufferBarriers;
        }

        /** Texture memory dependencies and layout transitions derived from the merged pass order. */
        public dev.chunkover.shandy.api.TextureBarrierPlanner.Plan textureBarrierPlan() {
            return textureBarriers;
        }

        public Set<RenderCapability> requiredCapabilities() {
            EnumSet<RenderCapability> required = EnumSet.noneOf(RenderCapability.class);
            required.addAll(textures.requiredCapabilities());
            required.addAll(buffers.requiredCapabilities());
            return Set.copyOf(required);
        }

        public AllocatedGraph allocate(RenderBackend backend,
                TransientResourceAllocator.ResourceFactory<Object> textureFactory,
                BufferResourceAllocator.ResourceFactory<Object> bufferFactory) {
            Objects.requireNonNull(backend, "backend");
            Objects.requireNonNull(textureFactory, "textureFactory");
            Objects.requireNonNull(bufferFactory, "bufferFactory");
            Set<RenderCapability> required = requiredCapabilities();
            if (!backend.capabilities().supportsAll(required)) {
                EnumSet<RenderCapability> missing = EnumSet.noneOf(RenderCapability.class);
                missing.addAll(required);
                missing.removeAll(backend.capabilities().supported());
                throw new UnsupportedOperationException("Backend lacks unified graph capabilities: " + missing);
            }

            RenderGraphRuntime.AllocatedGraph<Object> allocatedTextures =
                    textures.allocate(backend, textureFactory);
            try {
                BufferGraphRuntime.AllocatedGraph allocatedBuffers =
                        buffers.allocate(backend, bufferFactory);
                return new AllocatedGraph(compiled, allocatedTextures, allocatedBuffers, bufferBarriers, textureBarriers);
            } catch (RuntimeException | Error failure) {
                try {
                    allocatedTextures.close();
                } catch (RuntimeException | Error cleanupFailure) {
                    failure.addSuppressed(cleanupFailure);
                }
                throw failure;
            }
        }
    }

    public static final class AllocatedGraph implements AutoCloseable {
        private final UnifiedRenderGraphCompiler.CompiledGraph compiled;
        private final RenderGraphRuntime.AllocatedGraph<Object> textures;
        private final BufferGraphRuntime.AllocatedGraph buffers;
        private final dev.chunkover.shandy.api.BufferBarrierPlanner.Plan bufferBarriers;
        private final dev.chunkover.shandy.api.TextureBarrierPlanner.Plan textureBarriers;
        private final AtomicBoolean closed = new AtomicBoolean();

        private AllocatedGraph(UnifiedRenderGraphCompiler.CompiledGraph compiled,
                RenderGraphRuntime.AllocatedGraph<Object> textures,
                BufferGraphRuntime.AllocatedGraph buffers,
                dev.chunkover.shandy.api.BufferBarrierPlanner.Plan bufferBarriers,
                dev.chunkover.shandy.api.TextureBarrierPlanner.Plan textureBarriers) {
            this.compiled = compiled;
            this.textures = textures;
            this.buffers = buffers;
            this.bufferBarriers = bufferBarriers;
            this.textureBarriers = textureBarriers;
        }

        public UnifiedRenderGraphCompiler.CompiledGraph compiled() {
            ensureOpen();
            return compiled;
        }

        public int texturePhysicalAllocationCount() {
            ensureOpen();
            return textures.physicalAllocationCount();
        }

        public int bufferPhysicalAllocationCount() {
            ensureOpen();
            return buffers.physicalAllocationCount();
        }

        /** Buffer memory dependencies for the exact merged schedule being executed. */
        public dev.chunkover.shandy.api.BufferBarrierPlanner.Plan bufferBarrierPlan() {
            ensureOpen();
            return bufferBarriers;
        }

        /** Texture memory dependencies and layout transitions for the executed merged schedule. */
        public dev.chunkover.shandy.api.TextureBarrierPlanner.Plan textureBarrierPlan() {
            ensureOpen();
            return textureBarriers;
        }

        public UnifiedRenderGraphExecutor.ExecutionScope executeScoped(
                UnifiedRenderGraphExecutor.TextureResolver textureResolver,
                UnifiedRenderGraphExecutor.BufferResolver bufferResolver,
                UnifiedRenderGraphExecutor.PassExecutor passExecutor) {
            ensureOpen();
            return UnifiedRenderGraphExecutor.executeScoped(compiled, textures, buffers,
                    textureResolver, bufferResolver, passExecutor);
        }

        private void ensureOpen() {
            if (closed.get()) throw new IllegalStateException("Unified allocated graph is closed");
        }

        @Override public void close() {
            if (!closed.compareAndSet(false, true)) return;
            RuntimeException failure = null;
            Error fatalFailure = null;
            try {
                buffers.close();
            } catch (RuntimeException closeFailure) {
                failure = new IllegalStateException("Failed to close unified buffer allocations");
                failure.addSuppressed(closeFailure);
            } catch (Error closeFailure) {
                fatalFailure = closeFailure;
            }
            try {
                textures.close();
            } catch (RuntimeException closeFailure) {
                if (failure == null) failure = new IllegalStateException("Failed to close unified texture allocations");
                failure.addSuppressed(closeFailure);
            } catch (Error closeFailure) {
                if (fatalFailure == null) fatalFailure = closeFailure;
                else fatalFailure.addSuppressed(closeFailure);
            }
            if (fatalFailure != null) {
                if (failure != null) fatalFailure.addSuppressed(failure);
                throw fatalFailure;
            }
            if (failure != null) throw failure;
        }
    }
}
