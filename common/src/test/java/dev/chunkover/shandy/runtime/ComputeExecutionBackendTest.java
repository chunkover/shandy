package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ComputeDispatch;
import dev.chunkover.shandy.api.ComputeLimits;
import dev.chunkover.shandy.api.ComputePipelineDescriptor;
import dev.chunkover.shandy.api.RenderResourceDescriptor;
import dev.chunkover.shandy.api.ShaderBindingLayout;
import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;
import dev.chunkover.shandy.api.UnifiedRenderGraph;
import dev.chunkover.shandy.api.UnifiedRenderGraphCompiler;
import dev.chunkover.shandy.api.VersionedBufferGraph;
import dev.chunkover.shandy.api.VersionedRenderGraph;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ComputeExecutionBackendTest {
    private static final ComputePipelineDescriptor DESCRIPTOR = new ComputePipelineDescriptor(
            ShaderResourceId.parse("example:compute/main"), ShaderBindingLayout.empty(),
            new ComputePipelineDescriptor.WorkgroupSize(8, 4, 2));

    @Test
    void recordsDispatchAndRetainsPipelineUntilGpuCompletion() {
        var repository = new ShaderSourceRepository();
        repository.publish(ShaderSourceMap.builder()
                .shader(DESCRIPTOR.shader(), ShaderStage.COMPUTE,
                        "layout(local_size_x=8, local_size_y=4, local_size_z=2) in; void main() {}")
                .build());
        var backend = new FakeBackend();
        var runtime = new ComputePipelineRuntime<TestPipeline>(
                repository, Runnable::run, Runnable::run, backend);
        var pipeline = new TestPipeline();
        backend.nextPipeline = pipeline;
        assertTrue(runtime.reload(DESCRIPTOR).join().published());

        var graph = computeGraph();
        var execution = runtime.beginExecution();
        var releasedResources = new AtomicInteger();
        var graphScope = UnifiedRenderGraphExecutor.executeScoped(graph, null, null,
                (version, descriptor) -> new ResourceLease<>(new Object(), releasedResources::incrementAndGet),
                (version, descriptor) -> new ResourceLease<>(new Object(), releasedResources::incrementAndGet),
                context -> {
                    var dispatch = execution.dispatch(context, new ComputeDispatch.Extent(17, 9, 3));
                    assertEquals(new ComputeDispatch.WorkgroupCount(3, 3, 2), dispatch.workgroups());
                    execution.memoryBarrier(Set.of(ComputeExecutionBackend.Barrier.STORAGE_TEXTURE));
                });

        var completion = backend.completion;
        execution.submit(graphScope);
        runtime.close();
        assertFalse(pipeline.closed);
        assertEquals(0, releasedResources.get());
        assertEquals(1, backend.batch.dispatchCount);
        assertEquals(Set.of(ComputeExecutionBackend.Barrier.STORAGE_TEXTURE), backend.batch.barriers);
        assertTrue(backend.batch.closed);

        completion.complete(null);
        assertTrue(pipeline.closed);
        assertEquals(1, releasedResources.get());
        repository.close();
    }

    @Test
    void rejectsDispatchFromGraphicsPass() {
        var repository = new ShaderSourceRepository();
        repository.publish(ShaderSourceMap.builder()
                .shader(DESCRIPTOR.shader(), ShaderStage.COMPUTE,
                        "layout(local_size_x=8, local_size_y=4, local_size_z=2) in; void main() {}")
                .build());
        var backend = new FakeBackend();
        var runtime = new ComputePipelineRuntime<TestPipeline>(
                repository, Runnable::run, Runnable::run, backend);
        backend.nextPipeline = new TestPipeline();
        assertTrue(runtime.reload(DESCRIPTOR).join().published());
        var execution = runtime.beginExecution();

        var output = new RenderResourceDescriptor("test:output", RenderResourceDescriptor.Format.RGBA8,
                16, 16, 1, Set.of(RenderResourceDescriptor.Usage.COLOR_ATTACHMENT),
                RenderResourceDescriptor.Ownership.PERSISTENT);
        var graphics = new VersionedRenderGraph(List.of(output), List.of(
                new VersionedRenderGraph.Pass("test:graphics", List.of(), List.of(
                        new VersionedRenderGraph.OutputSlot("out",
                                new VersionedRenderGraph.ResourceVersion("test:output", 1),
                                VersionedRenderGraph.SlotType.anyColor())))));
        var compiled = UnifiedRenderGraphCompiler.compile(new UnifiedRenderGraph(
                graphics, new VersionedBufferGraph(List.of(), List.of())));
        var resolver = (UnifiedRenderGraphExecutor.TextureResolver)
                (version, descriptor) -> new ResourceLease<>(new Object(), () -> {});
        var scope = UnifiedRenderGraphExecutor.executeScoped(compiled, null, null, resolver,
                (version, descriptor) -> new ResourceLease<>(new Object(), () -> {}),
                context -> assertThrows(IllegalArgumentException.class,
                        () -> execution.dispatch(context, new ComputeDispatch.Extent(1, 1, 1))));
        scope.close();
        execution.close();
        runtime.close();
        repository.close();
    }

    private static UnifiedRenderGraphCompiler.CompiledGraph computeGraph() {
        var output = new RenderResourceDescriptor("test:storage_output",
                RenderResourceDescriptor.Format.RGBA8, 16, 16, 1,
                Set.of(RenderResourceDescriptor.Usage.STORAGE),
                RenderResourceDescriptor.Ownership.PERSISTENT);
        var pass = new VersionedRenderGraph.Pass("test:compute", List.of(), List.of(
                new VersionedRenderGraph.OutputSlot("result",
                        new VersionedRenderGraph.ResourceVersion("test:storage_output", 1),
                        VersionedRenderGraph.SlotType.anyColor(),
                        VersionedRenderGraph.AttachmentOps.storageWrite())),
                VersionedRenderGraph.PassKind.COMPUTE);
        return UnifiedRenderGraphCompiler.compile(new UnifiedRenderGraph(
                new VersionedRenderGraph(List.of(output), List.of(pass)),
                new VersionedBufferGraph(List.of(), List.of())));
    }

    private static final class FakeBackend implements ComputeExecutionBackend<TestPipeline> {
        private final CompletableFuture<Void> completion = new CompletableFuture<>();
        private TestPipeline nextPipeline;
        private FakeBatch batch;

        @Override public ComputeLimits limits() {
            return new ComputeLimits(256, 256, 64, 256, 65535, 65535, 65535);
        }

        @Override public CompletableFuture<Optional<TestPipeline>> compile(
                ComputePipelineDescriptor descriptor, ShaderProgramPreprocessor.StageSource source) {
            return CompletableFuture.completedFuture(Optional.of(nextPipeline));
        }

        @Override public Batch<TestPipeline> beginBatch() {
            batch = new FakeBatch(completion);
            return batch;
        }
    }

    private static final class FakeBatch implements ComputeExecutionBackend.Batch<TestPipeline> {
        private final CompletableFuture<Void> completion;
        private int dispatchCount;
        private Set<ComputeExecutionBackend.Barrier> barriers = Set.of();
        private boolean closed;

        private FakeBatch(CompletableFuture<Void> completion) { this.completion = completion; }
        @Override public void dispatch(TestPipeline pipeline, ComputeDispatch dispatch,
                ShaderBindingResolver.ResolvedBindings bindings) {
            assertNotNull(pipeline);
            assertEquals(3, dispatch.workgroups().x());
            assertTrue(bindings.bindings().isEmpty());
            dispatchCount++;
        }
        @Override public void memoryBarrier(Set<ComputeExecutionBackend.Barrier> barriers) {
            this.barriers = Set.copyOf(barriers);
        }
        @Override public CompletionStage<Void> submit() { return completion; }
        @Override public void close() { closed = true; }
    }

    private static final class TestPipeline implements AutoCloseable {
        private boolean closed;
        @Override public void close() { closed = true; }
    }
}
