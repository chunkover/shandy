package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ShaderSourceRepositoryTest {
    private static ShaderResourceId id(String value) {
        return ShaderResourceId.parse(value);
    }

    @Test
    void publishesMonotonicallyIncreasingGenerations() {
        ShaderSourceRepository repository = new ShaderSourceRepository();
        var first = repository.publish(ShaderSourceMap.builder().build());
        var second = repository.publish(ShaderSourceMap.builder().build());

        assertEquals(1L, first.generation());
        assertEquals(2L, second.generation());
        assertSame(second, repository.snapshot());
    }

    @Test
    void capturedSnapshotsRemainStableAfterPublication() {
        ShaderSourceRepository repository = new ShaderSourceRepository();
        var firstMap = ShaderSourceMap.builder()
                .shader(id("example:test"), dev.chunkover.shandy.api.ShaderStage.FRAGMENT, "first")
                .build();
        var secondMap = ShaderSourceMap.builder()
                .shader(id("example:test"), dev.chunkover.shandy.api.ShaderStage.FRAGMENT, "second")
                .build();

        var first = repository.publish(firstMap);
        repository.publish(secondMap);

        assertEquals("first", first.find(id("example:test"),
                dev.chunkover.shandy.api.ShaderStage.FRAGMENT).orElseThrow());
        assertEquals("second", repository.snapshot().find(id("example:test"),
                dev.chunkover.shandy.api.ShaderStage.FRAGMENT).orElseThrow());
    }

    @Test
    void retiresOldGenerationOnlyAfterItsLastLeaseCloses() {
        ShaderSourceRepository repository = new ShaderSourceRepository();
        AtomicInteger disposed = new AtomicInteger();
        var oldSnapshot = repository.publish(ShaderSourceMap.builder()
                .include(id("example:include"), "const float A = 1.0;")
                .build(), disposed::incrementAndGet);
        var firstLease = repository.acquire();
        var secondLease = repository.acquire();

        assertSame(oldSnapshot, firstLease.snapshot());
        repository.publish(ShaderSourceMap.builder().build());

        assertEquals(0, disposed.get());
        assertEquals("const float A = 1.0;",
                firstLease.snapshot().findInclude(id("example:include")).orElseThrow());

        firstLease.close();
        assertEquals(0, disposed.get());
        secondLease.close();
        assertEquals(1, disposed.get());
        secondLease.close();
        assertEquals(1, disposed.get());
    }

    @Test
    void disposesImmediatelyWhenRetiredGenerationHasNoLeases() {
        ShaderSourceRepository repository = new ShaderSourceRepository();
        AtomicInteger disposed = new AtomicInteger();

        repository.publish(ShaderSourceMap.builder().build(), disposed::incrementAndGet);
        repository.publish(ShaderSourceMap.builder().build());

        assertEquals(1, disposed.get());
    }

    @Test
    void repositoryCloseRetiresCurrentGenerationAndWaitsForLeases() {
        ShaderSourceRepository repository = new ShaderSourceRepository();
        AtomicInteger disposed = new AtomicInteger();
        repository.publish(ShaderSourceMap.builder().build(), disposed::incrementAndGet);
        var lease = repository.acquire();

        repository.close();
        assertEquals(0, disposed.get());
        assertThrows(IllegalStateException.class, repository::snapshot);
        assertThrows(IllegalStateException.class, repository::acquire);
        assertThrows(IllegalStateException.class,
                () -> repository.publish(ShaderSourceMap.builder().build()));

        lease.close();
        assertEquals(1, disposed.get());
        repository.close();
        assertEquals(1, disposed.get());
    }

    @Test
    void rejectsUseOfClosedSnapshotLease() {
        ShaderSourceRepository repository = new ShaderSourceRepository();
        var lease = repository.acquire();
        lease.close();

        assertTrue(lease.isClosed());
        assertThrows(IllegalStateException.class, lease::snapshot);
    }
}
