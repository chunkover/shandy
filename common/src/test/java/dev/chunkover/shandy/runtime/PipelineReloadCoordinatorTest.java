package dev.chunkover.shandy.runtime;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class PipelineReloadCoordinatorTest {
    private static final class FakePipeline implements AutoCloseable {
        private final AtomicInteger closeCount = new AtomicInteger();

        @Override
        public void close() {
            closeCount.incrementAndGet();
        }
    }

    @Test
    void firstSuccessfulCompilationBootstrapsAnEmptyCache() {
        FakePipeline first = new FakePipeline();
        PipelineCache<FakePipeline> cache = new PipelineCache<>();
        ArrayDeque<Runnable> publication = new ArrayDeque<>();
        PipelineReloadCoordinator<FakePipeline> coordinator =
                new PipelineReloadCoordinator<>(cache, publication::add, Runnable::run);
        CompletableFuture<Optional<FakePipeline>> compilation = new CompletableFuture<>();

        CompletableFuture<Boolean> result = coordinator.submit(compilation);
        compilation.complete(Optional.of(first));
        publication.remove().run();

        assertTrue(result.join());
        assertEquals(1, cache.generation());
        try (var lease = cache.tryAcquire().orElseThrow()) {
            assertSame(first, lease.value());
        }

        coordinator.close();
        cache.close();
        assertEquals(1, first.closeCount.get());
    }

    @Test
    void publishesOnlyNewestCompilationAndDisposesObsoleteCandidate() {
        FakePipeline initial = new FakePipeline();
        FakePipeline obsolete = new FakePipeline();
        FakePipeline newest = new FakePipeline();
        PipelineCache<FakePipeline> cache = new PipelineCache<>(initial);
        ArrayDeque<Runnable> publication = new ArrayDeque<>();
        ArrayDeque<Runnable> disposal = new ArrayDeque<>();
        PipelineReloadCoordinator<FakePipeline> coordinator =
                new PipelineReloadCoordinator<>(cache, publication::add, disposal::add);
        CompletableFuture<Optional<FakePipeline>> oldCompilation = new CompletableFuture<>();
        CompletableFuture<Optional<FakePipeline>> newCompilation = new CompletableFuture<>();

        CompletableFuture<Boolean> oldResult = coordinator.submit(oldCompilation);
        CompletableFuture<Boolean> newResult = coordinator.submit(newCompilation);
        oldCompilation.complete(Optional.of(obsolete));
        newCompilation.complete(Optional.of(newest));

        assertEquals(2, publication.size());
        publication.remove().run();
        assertFalse(oldResult.join());
        assertEquals(1, disposal.size());
        disposal.remove().run();
        assertEquals(1, obsolete.closeCount.get());

        publication.remove().run();
        assertTrue(newResult.join());
        assertEquals(2, cache.generation());
        try (var lease = cache.acquire()) {
            assertSame(newest, lease.value());
        }

        coordinator.close();
        cache.close();
        assertEquals(1, initial.closeCount.get());
        assertEquals(1, newest.closeCount.get());
    }

    @Test
    void emptyCompilationKeepsCurrentPipeline() {
        FakePipeline initial = new FakePipeline();
        PipelineCache<FakePipeline> cache = new PipelineCache<>(initial);
        ArrayDeque<Runnable> publication = new ArrayDeque<>();
        PipelineReloadCoordinator<FakePipeline> coordinator =
                new PipelineReloadCoordinator<>(cache, publication::add, Runnable::run);
        CompletableFuture<Optional<FakePipeline>> compilation = new CompletableFuture<>();

        CompletableFuture<Boolean> result = coordinator.submit(compilation);
        compilation.complete(Optional.empty());
        publication.remove().run();

        assertFalse(result.join());
        assertEquals(1, cache.generation());
        assertEquals(0, initial.closeCount.get());

        coordinator.close();
        cache.close();
        assertEquals(1, initial.closeCount.get());
    }

    @Test
    void invalidationDiscardsCompilationThatCompletesLater() {
        FakePipeline initial = new FakePipeline();
        FakePipeline candidate = new FakePipeline();
        PipelineCache<FakePipeline> cache = new PipelineCache<>(initial);
        ArrayDeque<Runnable> publication = new ArrayDeque<>();
        ArrayDeque<Runnable> disposal = new ArrayDeque<>();
        PipelineReloadCoordinator<FakePipeline> coordinator =
                new PipelineReloadCoordinator<>(cache, publication::add, disposal::add);
        CompletableFuture<Optional<FakePipeline>> compilation = new CompletableFuture<>();

        CompletableFuture<Boolean> result = coordinator.submit(compilation);
        coordinator.invalidatePending();
        compilation.complete(Optional.of(candidate));
        publication.remove().run();

        assertFalse(result.join());
        assertEquals(1, disposal.size());
        disposal.remove().run();
        assertEquals(1, candidate.closeCount.get());
        assertEquals(1, cache.generation());

        coordinator.close();
        cache.close();
    }

    @Test
    void compilationFailureLeavesCurrentPipelineUntouched() {
        FakePipeline initial = new FakePipeline();
        PipelineCache<FakePipeline> cache = new PipelineCache<>(initial);
        ArrayDeque<Runnable> publication = new ArrayDeque<>();
        PipelineReloadCoordinator<FakePipeline> coordinator =
                new PipelineReloadCoordinator<>(cache, publication::add, Runnable::run);
        CompletableFuture<Optional<FakePipeline>> compilation = new CompletableFuture<>();

        CompletableFuture<Boolean> result = coordinator.submit(compilation);
        IllegalStateException failure = new IllegalStateException("compile failed");
        compilation.completeExceptionally(failure);
        publication.remove().run();

        assertSame(failure, assertThrows(java.util.concurrent.CompletionException.class, result::join)
                .getCause());
        assertEquals(1, cache.generation());
        assertEquals(0, initial.closeCount.get());

        coordinator.close();
        cache.close();
    }

    @Test
    void closedCoordinatorRejectsNewRequestsAndInvalidatesPendingOnes() {
        FakePipeline initial = new FakePipeline();
        FakePipeline candidate = new FakePipeline();
        PipelineCache<FakePipeline> cache = new PipelineCache<>(initial);
        ArrayDeque<Runnable> publication = new ArrayDeque<>();
        ArrayDeque<Runnable> disposal = new ArrayDeque<>();
        PipelineReloadCoordinator<FakePipeline> coordinator =
                new PipelineReloadCoordinator<>(cache, publication::add, disposal::add);
        CompletableFuture<Optional<FakePipeline>> compilation = new CompletableFuture<>();

        CompletableFuture<Boolean> result = coordinator.submit(compilation);
        coordinator.close();
        compilation.complete(Optional.of(candidate));
        publication.remove().run();

        assertFalse(result.join());
        assertThrows(IllegalStateException.class,
                () -> coordinator.submit(CompletableFuture.completedFuture(Optional.empty())));
        assertEquals(1, disposal.size());
        disposal.remove().run();
        assertEquals(1, candidate.closeCount.get());

        cache.close();
        assertEquals(1, initial.closeCount.get());
    }
}
