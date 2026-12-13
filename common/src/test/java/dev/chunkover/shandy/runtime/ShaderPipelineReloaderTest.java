package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ShaderPipelineReloaderTest {
    private static final ShaderResourceId PROGRAM = ShaderResourceId.parse("example:post/test");

    @Test
    void preprocessesCompilesAndPublishesTheProgram() {
        ShaderSourceRepository sources = new ShaderSourceRepository();
        sources.publish(ShaderSourceMap.builder()
                .shader(PROGRAM, ShaderStage.VERTEX, "void main() {}")
                .shader(PROGRAM, ShaderStage.FRAGMENT, "void main() {}")
                .build());

        TestPipeline initial = new TestPipeline();
        TestPipeline replacement = new TestPipeline();
        PipelineCache<TestPipeline> cache = new PipelineCache<>(initial);
        PipelineReloadCoordinator<TestPipeline> publication =
                new PipelineReloadCoordinator<>(cache, Runnable::run, Runnable::run);
        AtomicInteger compileCalls = new AtomicInteger();
        ShaderPipelineReloader<TestPipeline> reloader = new ShaderPipelineReloader<>(
                sources, publication, program -> {
                    compileCalls.incrementAndGet();
                    assertEquals(PROGRAM, program.id());
                    return CompletableFuture.completedFuture(Optional.of(replacement));
                });

        var result = reloader.reload(PROGRAM).join();

        assertTrue(result.published());
        assertTrue(result.preprocessingSuccessful());
        assertEquals(1, compileCalls.get());
        assertEquals(2, cache.generation());
        assertTrue(initial.closed);
        reloader.close();
        cache.close();
        sources.close();
        assertTrue(replacement.closed);
    }

    @Test
    void preprocessingFailureDoesNotInvokeCompilerOrReplaceCurrentPipeline() {
        ShaderSourceRepository sources = new ShaderSourceRepository();
        TestPipeline initial = new TestPipeline();
        PipelineCache<TestPipeline> cache = new PipelineCache<>(initial);
        PipelineReloadCoordinator<TestPipeline> publication =
                new PipelineReloadCoordinator<>(cache, Runnable::run, Runnable::run);
        AtomicInteger compileCalls = new AtomicInteger();
        ShaderPipelineReloader<TestPipeline> reloader = new ShaderPipelineReloader<>(
                sources, publication, program -> {
                    compileCalls.incrementAndGet();
                    return CompletableFuture.completedFuture(Optional.empty());
                });

        var result = reloader.reload(PROGRAM).join();

        assertFalse(result.published());
        assertFalse(result.preprocessingSuccessful());
        assertEquals(2, result.diagnostics().size());
        assertEquals(0, compileCalls.get());
        assertEquals(1, cache.generation());
        assertFalse(initial.closed);
        reloader.close();
        cache.close();
        sources.close();
        assertTrue(initial.closed);
    }

    @Test
    void retainsSourceSnapshotUntilAsynchronousCompilationCompletes() {
        ShaderSourceRepository sources = new ShaderSourceRepository();
        sources.publish(ShaderSourceMap.builder()
                .shader(PROGRAM, ShaderStage.VERTEX, "vertex-old")
                .shader(PROGRAM, ShaderStage.FRAGMENT, "fragment-old")
                .build());
        TestPipeline initial = new TestPipeline();
        PipelineCache<TestPipeline> cache = new PipelineCache<>(initial);
        PipelineReloadCoordinator<TestPipeline> publication =
                new PipelineReloadCoordinator<>(cache, Runnable::run, Runnable::run);
        CompletableFuture<Optional<TestPipeline>> pending = new CompletableFuture<>();
        ShaderPipelineReloader<TestPipeline> reloader = new ShaderPipelineReloader<>(
                sources, publication, program -> {
                    assertEquals("vertex-old", program.vertex().source());
                    return pending;
                });

        CompletableFuture<ShaderPipelineReloader.ReloadResult> result = reloader.reload(PROGRAM);
        sources.publish(ShaderSourceMap.builder()
                .shader(PROGRAM, ShaderStage.VERTEX, "vertex-new")
                .shader(PROGRAM, ShaderStage.FRAGMENT, "fragment-new")
                .build());

        TestPipeline replacement = new TestPipeline();
        pending.complete(Optional.of(replacement));

        assertTrue(result.join().published());
        reloader.close();
        cache.close();
        sources.close();
        assertTrue(replacement.closed);
    }

    @Test
    void synchronousCompilerFailureReleasesSourceLeaseAndPreservesCurrentPipeline() {
        ShaderSourceRepository sources = new ShaderSourceRepository();
        AtomicInteger disposed = new AtomicInteger();
        sources.publish(ShaderSourceMap.builder()
                .shader(PROGRAM, ShaderStage.VERTEX, "vertex")
                .shader(PROGRAM, ShaderStage.FRAGMENT, "fragment")
                .build(), disposed::incrementAndGet);
        TestPipeline initial = new TestPipeline();
        PipelineCache<TestPipeline> cache = new PipelineCache<>(initial);
        PipelineReloadCoordinator<TestPipeline> publication =
                new PipelineReloadCoordinator<>(cache, Runnable::run, Runnable::run);
        IllegalStateException compilerFailure = new IllegalStateException("compiler setup failed");
        ShaderPipelineReloader<TestPipeline> reloader = new ShaderPipelineReloader<>(
                sources, publication, program -> {
                    throw compilerFailure;
                });

        var result = reloader.reload(PROGRAM);

        assertSame(compilerFailure, assertThrows(
                java.util.concurrent.CompletionException.class, result::join).getCause());
        assertEquals(0, disposed.get());
        sources.publish(ShaderSourceMap.builder().build());
        assertEquals(1, disposed.get());
        assertEquals(1, cache.generation());
        assertFalse(initial.closed);
        reloader.close();
        cache.close();
        sources.close();
        assertTrue(initial.closed);
    }

    @Test
    void asynchronousCompilerFailureReleasesSourceLeaseAndPreservesCurrentPipeline() {
        ShaderSourceRepository sources = new ShaderSourceRepository();
        AtomicInteger disposed = new AtomicInteger();
        sources.publish(ShaderSourceMap.builder()
                .shader(PROGRAM, ShaderStage.VERTEX, "vertex")
                .shader(PROGRAM, ShaderStage.FRAGMENT, "fragment")
                .build(), disposed::incrementAndGet);
        TestPipeline initial = new TestPipeline();
        PipelineCache<TestPipeline> cache = new PipelineCache<>(initial);
        PipelineReloadCoordinator<TestPipeline> publication =
                new PipelineReloadCoordinator<>(cache, Runnable::run, Runnable::run);
        CompletableFuture<Optional<TestPipeline>> pending = new CompletableFuture<>();
        ShaderPipelineReloader<TestPipeline> reloader = new ShaderPipelineReloader<>(
                sources, publication, program -> pending);

        var result = reloader.reload(PROGRAM);
        sources.publish(ShaderSourceMap.builder().build());
        assertEquals(0, disposed.get());

        pending.completeExceptionally(new IllegalArgumentException("shader compile failed"));

        assertThrows(java.util.concurrent.CompletionException.class, result::join);
        assertEquals(1, disposed.get());
        assertEquals(1, cache.generation());
        assertFalse(initial.closed);
        reloader.close();
        cache.close();
        sources.close();
        assertTrue(initial.closed);
    }

    @Test
    void failedNewerPreprocessingAttemptInvalidatesOlderPendingCompilation() {
        ShaderSourceRepository sources = new ShaderSourceRepository();
        sources.publish(ShaderSourceMap.builder()
                .shader(PROGRAM, ShaderStage.VERTEX, "vertex")
                .shader(PROGRAM, ShaderStage.FRAGMENT, "fragment")
                .build());
        TestPipeline initial = new TestPipeline();
        TestPipeline obsolete = new TestPipeline();
        PipelineCache<TestPipeline> cache = new PipelineCache<>(initial);
        PipelineReloadCoordinator<TestPipeline> publication =
                new PipelineReloadCoordinator<>(cache, Runnable::run, Runnable::run);
        CompletableFuture<Optional<TestPipeline>> pending = new CompletableFuture<>();
        ShaderPipelineReloader<TestPipeline> reloader = new ShaderPipelineReloader<>(
                sources, publication, program -> pending);

        var olderReload = reloader.reload(PROGRAM);
        sources.publish(ShaderSourceMap.builder().build());
        var failedNewerReload = reloader.reload(PROGRAM);

        assertFalse(failedNewerReload.join().preprocessingSuccessful());
        pending.complete(Optional.of(obsolete));

        assertFalse(olderReload.join().published());
        assertTrue(obsolete.closed);
        assertEquals(1, cache.generation());
        assertFalse(initial.closed);

        reloader.close();
        cache.close();
        sources.close();
        assertTrue(initial.closed);
    }

    @Test
    void recoversAfterMissingFragmentStageAppearsInLaterSourceGeneration() {
        ShaderSourceRepository sources = new ShaderSourceRepository();
        sources.publish(ShaderSourceMap.builder()
                .shader(PROGRAM, ShaderStage.VERTEX, "void main() {}")
                .build());
        TestPipeline initial = new TestPipeline();
        TestPipeline replacement = new TestPipeline();
        PipelineCache<TestPipeline> cache = new PipelineCache<>(initial);
        PipelineReloadCoordinator<TestPipeline> publication =
                new PipelineReloadCoordinator<>(cache, Runnable::run, Runnable::run);
        AtomicInteger compileCalls = new AtomicInteger();
        ShaderPipelineReloader<TestPipeline> reloader = new ShaderPipelineReloader<>(
                sources, publication, program -> {
                    compileCalls.incrementAndGet();
                    return CompletableFuture.completedFuture(Optional.of(replacement));
                });

        var failed = reloader.reload(PROGRAM).join();

        assertFalse(failed.preprocessingSuccessful());
        assertFalse(failed.published());
        assertEquals(0, compileCalls.get());
        assertEquals(1, cache.generation());
        assertFalse(initial.closed);

        sources.publish(ShaderSourceMap.builder()
                .shader(PROGRAM, ShaderStage.VERTEX, "void main() {}")
                .shader(PROGRAM, ShaderStage.FRAGMENT, "void main() {}")
                .build());
        var recovered = reloader.reload(PROGRAM).join();

        assertTrue(recovered.preprocessingSuccessful());
        assertTrue(recovered.published());
        assertEquals(1, compileCalls.get());
        assertEquals(2, cache.generation());
        assertTrue(initial.closed);

        reloader.close();
        cache.close();
        sources.close();
        assertTrue(replacement.closed);
    }

    @Test
    void recoversAfterMissingIncludeAppearsInLaterSourceGeneration() {
        ShaderSourceRepository sources = new ShaderSourceRepository();
        sources.publish(ShaderSourceMap.builder()
                .shader(PROGRAM, ShaderStage.VERTEX, "#include \\"example:common/math\\"\\nvoid main() {}")
                .shader(PROGRAM, ShaderStage.FRAGMENT, "void main() {}")
                .build());
        TestPipeline initial = new TestPipeline();
        TestPipeline replacement = new TestPipeline();
        PipelineCache<TestPipeline> cache = new PipelineCache<>(initial);
        PipelineReloadCoordinator<TestPipeline> publication =
                new PipelineReloadCoordinator<>(cache, Runnable::run, Runnable::run);
        AtomicInteger compileCalls = new AtomicInteger();
        ShaderPipelineReloader<TestPipeline> reloader = new ShaderPipelineReloader<>(
                sources, publication, program -> {
                    compileCalls.incrementAndGet();
                    assertTrue(program.vertex().source().contains("float square"));
                    return CompletableFuture.completedFuture(Optional.of(replacement));
                });

        var failed = reloader.reload(PROGRAM).join();

        assertFalse(failed.preprocessingSuccessful());
        assertFalse(failed.published());
        assertEquals(0, compileCalls.get());
        assertEquals(1, cache.generation());
        assertFalse(initial.closed);

        sources.publish(ShaderSourceMap.builder()
                .shader(PROGRAM, ShaderStage.VERTEX, "#include \\"example:common/math\\"\\nvoid main() {}")
                .shader(PROGRAM, ShaderStage.FRAGMENT, "void main() {}")
                .include(ShaderResourceId.parse("example:common/math"),
                        "float square(float x) { return x * x; }")
                .build());
        var recovered = reloader.reload(PROGRAM).join();

        assertTrue(recovered.preprocessingSuccessful());
        assertTrue(recovered.published());
        assertEquals(1, compileCalls.get());
        assertEquals(2, cache.generation());
        assertTrue(initial.closed);

        reloader.close();
        cache.close();
        sources.close();
        assertTrue(replacement.closed);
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
