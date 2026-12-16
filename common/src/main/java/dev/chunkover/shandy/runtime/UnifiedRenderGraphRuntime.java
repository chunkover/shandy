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
        var texturePrepared = RenderGraphRuntime.prepare(graph.textures());
        var bufferPrepared = BufferGraphRuntime.prepare(graph.buffers());
        return new PreparedGraph(compiled, texturePrepared, bufferPrepared);
    }

    public static final class PreparedGraph {
        private final UnifiedRenderGraphCompiler.CompiledGraph compiled;
        private final RenderGraphRuntime.PreparedGraph textures;
        private final BufferGraphRuntime.PreparedGraph buffers;

        private PreparedGraph(UnifiedRenderGraphCompiler.CompiledGraph compiled,
                RenderGraphRuntime.PreparedGraph textures, BufferGraphRuntime.PreparedGraph buffers) {
            this.compiled = compiled;
            this.textures = textures;
            this.buffers = buffers;
        }

        public UnifiedRenderGraphCompiler.CompiledGraph compiled() { return compiled; }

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
                return new AllocatedGraph(compiled, allocatedTextures, allocatedBuffers);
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
        private final AtomicBoolean closed = new AtomicBoolean();

        private AllocatedGraph(UnifiedRenderGraphCompiler.CompiledGraph compiled,
                RenderGraphRuntime.AllocatedGraph<Object> textures,
                BufferGraphRuntime.AllocatedGraph buffers) {
            this.compiled = compiled;
            this.textures = textures;
            this.buffers = buffers;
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
            try {
                buffers.close();
            } catch (RuntimeException closeFailure) {
                failure = new IllegalStateException("Failed to close unified buffer allocations");
                failure.addSuppressed(closeFailure);
            }
            try {
                textures.close();
            } catch (RuntimeException closeFailure) {
                if (failure == null) failure = new IllegalStateException("Failed to close unified texture allocations");
                failure.addSuppressed(closeFailure);
            }
            if (failure != null) throw failure;
        }
    }
}
