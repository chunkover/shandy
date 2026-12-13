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
}
