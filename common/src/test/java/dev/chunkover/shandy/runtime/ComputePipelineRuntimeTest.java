package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ComputePipelineDescriptor;
import dev.chunkover.shandy.api.ShaderBindingLayout;
import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class ComputePipelineRuntimeTest {
    private static ComputePipelineDescriptor descriptor() {
        return new ComputePipelineDescriptor(ShaderResourceId.parse("example:compute/main"),
                ShaderBindingLayout.empty(),
                new ComputePipelineDescriptor.WorkgroupSize(8, 4, 2));
    }

    private static ShaderSourceMap sources(String body) {
        return ShaderSourceMap.builder()
                .shader(ShaderResourceId.parse("example:compute/main"), ShaderStage.COMPUTE,
                        "#version 450\nlayout(local_size_x=8, local_size_y=4, local_size_z=2) in;\n" + body)
                .build();
    }

    @Test
    void compilesPublishesAndRetiresPipelinesAfterOutstandingDispatchLease() {
        var repository = new ShaderSourceRepository();
        repository.publish(sources("void main() {}"));
        var runtime = new ComputePipelineRuntime<TestPipeline>(
                repository, Runnable::run, Runnable::run,
                (ignored, source) -> CompletableFuture.completedFuture(Optional.of(new TestPipeline())));

        var reload = runtime.reload(descriptor()).join();
        assertTrue(reload.published());
        assertEquals(1, runtime.generation());

        var lease = runtime.acquire();
        var replacement = runtime.reload(descriptor()).join();
        assertTrue(replacement.published());
        assertFalse(lease.value().closed);
        lease.close();
        try (var active = runtime.acquire()) {
            assertNotNull(active.value());
        }

        runtime.close();
        repository.close();
    }

    @Test
    void invalidSourceDoesNotInvokeCompilerOrReplaceCurrentPipeline() {
        var repository = new ShaderSourceRepository();
        repository.publish(sources("void main() {}"));
        var first = new TestPipeline();
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var runtime = new ComputePipelineRuntime<TestPipeline>(
                repository, Runnable::run, Runnable::run,
                (ignored, source) -> {
                    calls.incrementAndGet();
                    return CompletableFuture.completedFuture(Optional.of(first));
                });
        assertTrue(runtime.reload(descriptor()).join().published());

        repository.publish(ShaderSourceMap.builder()
                .shader(ShaderResourceId.parse("example:compute/main"), ShaderStage.COMPUTE,
                        "#version 450\\nlayout(local_size_x=1, local_size_y=1, local_size_z=1) in;\\nvoid main() {}")
                .build());
        var rejected = runtime.reload(descriptor()).join();
        assertFalse(rejected.published());
        assertEquals(ComputeShaderValidator.Code.WORKGROUP_SIZE_MISMATCH,
                rejected.validationDiagnostic().orElseThrow().code());
        assertEquals(1, calls.get());
        assertFalse(first.closed);

        runtime.close();
        repository.close();
    }

    @Test
    void keepsSourceSnapshotLeasedUntilCompilationCompletes() {
        var repository = new ShaderSourceRepository();
        var oldDisposed = new java.util.concurrent.atomic.AtomicInteger();
        repository.publish(sources("void main() {}"), oldDisposed::incrementAndGet);
        var compilation = new CompletableFuture<Optional<TestPipeline>>();
        var runtime = new ComputePipelineRuntime<TestPipeline>(
                repository, Runnable::run, Runnable::run, (ignored, source) -> compilation);

        var reload = runtime.reload(descriptor());
        repository.publish(sources("void main() { uint x = 1u; }"));
        assertEquals(0, oldDisposed.get());

        compilation.complete(Optional.of(new TestPipeline()));
        assertTrue(reload.join().published());
        assertEquals(1, oldDisposed.get());

        runtime.close();
        repository.close();
    }

    private static final class TestPipeline implements AutoCloseable {
        private boolean closed;
        @Override public void close() { closed = true; }
    }
}
