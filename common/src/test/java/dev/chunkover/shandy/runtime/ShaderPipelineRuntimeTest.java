package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ShaderPipelineRuntimeTest {
    private static final ShaderResourceId PROGRAM = ShaderResourceId.parse("example:post/runtime");

    @Test
    void startsEmptyAndPublishesFirstCompiledPipeline() {
        ShaderSourceRepository sources = sources();
        TestPipeline first = new TestPipeline();
        AtomicInteger compileCalls = new AtomicInteger();
        ShaderPipelineRuntime<TestPipeline> runtime = new ShaderPipelineRuntime<>(
                sources, Runnable::run, Runnable::run, program -> {
                    compileCalls.incrementAndGet();
                    assertEquals(PROGRAM, program.id());
                    return CompletableFuture.completedFuture(Optional.of(first));
                });

        assertEquals(0, runtime.generation());
        assertTrue(runtime.tryAcquire().isEmpty());
        assertThrows(IllegalStateException.class, runtime::acquire);

        var result = runtime.reload(PROGRAM).join();

        assertTrue(result.published());
        assertEquals(1, compileCalls.get());
        assertEquals(1, runtime.generation());
        try (var lease = runtime.tryAcquire().orElseThrow()) {
            assertSame(first, lease.value());
        }

        runtime.close();
        sources.close();
        assertTrue(first.closed);
        assertThrows(IllegalStateException.class, runtime::tryAcquire);
    }

    @Test
    void closesPublishedPipelineAfterOutstandingLeaseAndOnDisposalExecutor() {
        ShaderSourceRepository sources = sources();
        TestPipeline first = new TestPipeline();
        ArrayDeque<Runnable> disposal = new ArrayDeque<>();
        ShaderPipelineRuntime<TestPipeline> runtime = new ShaderPipelineRuntime<>(
                sources, Runnable::run, disposal::add,
                program -> CompletableFuture.completedFuture(Optional.of(first)));

        assertTrue(runtime.reload(PROGRAM).join().published());
        var lease = runtime.acquire();
        runtime.close();

        assertFalse(first.closed);
        assertEquals(0, disposal.size());
        assertSame(first, lease.value());

        lease.close();
        assertEquals(1, disposal.size());
        assertFalse(first.closed);
        disposal.remove().run();
        assertTrue(first.closed);

        runtime.close();
        sources.close();
    }

    @Test
    void closingRuntimeInvalidatesPendingCompilationAndDisposesItsCandidate() {
        ShaderSourceRepository sources = sources();
        TestPipeline candidate = new TestPipeline();
        ArrayDeque<Runnable> publication = new ArrayDeque<>();
        ArrayDeque<Runnable> disposal = new ArrayDeque<>();
        CompletableFuture<Optional<TestPipeline>> pending = new CompletableFuture<>();
        ShaderPipelineRuntime<TestPipeline> runtime = new ShaderPipelineRuntime<>(
                sources, publication::add, disposal::add, program -> pending);

        var result = runtime.reload(PROGRAM);
        runtime.close();
        pending.complete(Optional.of(candidate));
        publication.remove().run();

        assertFalse(result.join().published());
        assertEquals(1, disposal.size());
        disposal.remove().run();
        assertTrue(candidate.closed);
        sources.close();
    }

    private static ShaderSourceRepository sources() {
        ShaderSourceRepository sources = new ShaderSourceRepository();
        sources.publish(ShaderSourceMap.builder()
                .shader(PROGRAM, ShaderStage.VERTEX, "void main() {}")
                .shader(PROGRAM, ShaderStage.FRAGMENT, "void main() {}")
                .build());
        return sources;
    }

    private static final class TestPipeline implements AutoCloseable {
        private boolean closed;

        @Override
        public void close() {
            assertFalse(closed, "pipeline must be closed exactly once");
            closed = true;
        }
    }
}
