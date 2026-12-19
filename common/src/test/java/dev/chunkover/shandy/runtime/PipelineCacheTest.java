package dev.chunkover.shandy.runtime;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class PipelineCacheTest {
    private static final class FakePipeline implements AutoCloseable {
        private final String name;
        private final AtomicInteger closeCount = new AtomicInteger();

        private FakePipeline(String name) {
            this.name = name;
        }

        @Override
        public void close() {
            closeCount.incrementAndGet();
        }
    }

    @Test
    void emptyCacheCanPublishItsFirstPipeline() {
        FakePipeline first = new FakePipeline("first");
        PipelineCache<FakePipeline> cache = new PipelineCache<>();

        assertEquals(0, cache.generation());
        assertTrue(cache.tryAcquire().isEmpty());
        assertThrows(IllegalStateException.class, cache::acquire);

        assertEquals(1, cache.replace(first));
        try (var lease = cache.tryAcquire().orElseThrow()) {
            assertSame(first, lease.value());
            assertEquals(1, lease.generation());
        }

        cache.close();
        assertEquals(1, first.closeCount.get());
    }

    @Test
    void emptyCacheDisposesFirstPipelineOnConfiguredExecutor() {
        FakePipeline first = new FakePipeline("first");
        java.util.ArrayDeque<Runnable> queue = new java.util.ArrayDeque<>();
        PipelineCache<FakePipeline> cache = PipelineCache.empty(queue::add);

        cache.replace(first);
        cache.close();

        assertEquals(1, queue.size());
        assertEquals(0, first.closeCount.get());
        queue.remove().run();
        assertEquals(1, first.closeCount.get());
    }

    @Test
    void publishesReplacementAndClosesUnleasedOldPipeline() {
        FakePipeline first = new FakePipeline("first");
        FakePipeline second = new FakePipeline("second");
        PipelineCache<FakePipeline> cache = new PipelineCache<>(first);

        assertEquals(1, cache.generation());
        assertEquals(2, cache.replace(second));
        assertEquals(1, first.closeCount.get());
        assertEquals(0, second.closeCount.get());
        try (var lease = cache.acquire()) {
            assertSame(second, lease.value());
            assertEquals(2, lease.generation());
        }

        cache.close();
        assertEquals(1, second.closeCount.get());
    }

    @Test
    void defersClosingReplacedPipelineUntilLastLeaseCloses() {
        FakePipeline first = new FakePipeline("first");
        FakePipeline second = new FakePipeline("second");
        PipelineCache<FakePipeline> cache = new PipelineCache<>(first);
        var firstLease = cache.acquire();
        var secondLease = cache.acquire();

        cache.replace(second);

        assertSame(first, firstLease.value());
        assertEquals(0, first.closeCount.get());
        firstLease.close();
        assertEquals(0, first.closeCount.get());
        secondLease.close();
        assertEquals(1, first.closeCount.get());

        cache.close();
        assertEquals(1, second.closeCount.get());
    }

    @Test
    void closingCacheDefersCurrentPipelineUntilOutstandingLeaseCloses() {
        FakePipeline pipeline = new FakePipeline("current");
        PipelineCache<FakePipeline> cache = new PipelineCache<>(pipeline);
        var lease = cache.acquire();

        cache.close();
        cache.close();

        assertEquals(0, pipeline.closeCount.get());
        assertThrows(IllegalStateException.class, cache::acquire);
        assertThrows(IllegalStateException.class, () -> cache.replace(new FakePipeline("late")));
        assertSame(pipeline, lease.value());

        lease.close();
        lease.close();
        assertEquals(1, pipeline.closeCount.get());
        assertThrows(IllegalStateException.class, lease::value);
    }

    @Test
    void rejectsReplacingWithSamePipelineInstance() {
        FakePipeline pipeline = new FakePipeline("same");
        PipelineCache<FakePipeline> cache = new PipelineCache<>(pipeline);

        assertThrows(IllegalArgumentException.class, () -> cache.replace(pipeline));
        assertEquals(0, pipeline.closeCount.get());
        cache.close();
    }

    @Test
    void rejectsNullInitialAndReplacementPipelines() {
        assertThrows(NullPointerException.class, () -> new PipelineCache<FakePipeline>(null));
        PipelineCache<FakePipeline> cache = new PipelineCache<>(new FakePipeline("initial"));

        assertThrows(NullPointerException.class, () -> cache.replace(null));
        cache.close();
    }

    @Test
    void dispatchesNativeDisposalThroughConfiguredExecutor() {
        FakePipeline pipeline = new FakePipeline("dispatched");
        java.util.ArrayDeque<Runnable> queue = new java.util.ArrayDeque<>();
        AtomicInteger dispatchCount = new AtomicInteger();
        PipelineCache<FakePipeline> cache = new PipelineCache<>(pipeline, task -> {
            dispatchCount.incrementAndGet();
            queue.add(task);
        });

        cache.close();

        assertEquals(1, dispatchCount.get());
        assertEquals(0, pipeline.closeCount.get());
        assertEquals(1, queue.size());

        queue.remove().run();
        assertEquals(1, pipeline.closeCount.get());
        cache.close();
        assertEquals(1, dispatchCount.get());
    }

    @Test
    void finalLeaseDispatchesRetiredPipelineDisposal() {
        FakePipeline first = new FakePipeline("leased");
        FakePipeline second = new FakePipeline("replacement");
        java.util.ArrayDeque<Runnable> queue = new java.util.ArrayDeque<>();
        PipelineCache<FakePipeline> cache = new PipelineCache<>(first, queue::add);
        var lease = cache.acquire();

        cache.replace(second);
        assertEquals(0, first.closeCount.get());

        lease.close();
        assertEquals(0, first.closeCount.get());
        assertEquals(1, queue.size());
        queue.remove().run();
        assertEquals(1, first.closeCount.get());

        cache.close();
        queue.remove().run();
        assertEquals(1, second.closeCount.get());
    }

    @Test
    void retriesDisposalWhenDispatcherRejectsBeforeTaskStarts() {
        FakePipeline pipeline = new FakePipeline("retry-dispatch");
        java.util.ArrayDeque<Runnable> queue = new java.util.ArrayDeque<>();
        AtomicInteger dispatchCount = new AtomicInteger();
        PipelineCache<FakePipeline> cache = new PipelineCache<>(pipeline, task -> {
            if (dispatchCount.incrementAndGet() == 1) {
                throw new IllegalStateException("render thread is not accepting tasks");
            }
            queue.add(task);
        });

        assertThrows(IllegalStateException.class, cache::close);
        assertEquals(1, dispatchCount.get());
        assertEquals(0, pipeline.closeCount.get());
        assertTrue(queue.isEmpty());

        assertDoesNotThrow(cache::close);
        assertEquals(2, dispatchCount.get());
        assertEquals(1, queue.size());
        assertEquals(0, pipeline.closeCount.get());

        queue.remove().run();
        assertEquals(1, pipeline.closeCount.get());
        assertDoesNotThrow(cache::close);
        assertEquals(2, dispatchCount.get());
        assertEquals(1, pipeline.closeCount.get());
    }

}
