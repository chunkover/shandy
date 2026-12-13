package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShaderSourceRepositoryTest {
    private static final ShaderResourceId SHADER =
            new ShaderResourceId("example", "post/test");

    @Test
    void startsWithAnEmptyGenerationZeroSnapshot() {
        ShaderSourceRepository repository = new ShaderSourceRepository();

        assertEquals(0L, repository.snapshot().generation());
        assertTrue(repository.snapshot().find(SHADER, ShaderStage.FRAGMENT).isEmpty());
    }

    @Test
    void publishesNewSnapshotWithIncreasingGeneration() {
        ShaderSourceRepository repository = new ShaderSourceRepository();
        ShaderSourceRepository.Snapshot published = repository.publish(source("new"));

        assertEquals(1L, published.generation());
        assertSame(published, repository.snapshot());
        assertEquals("new", repository.snapshot().find(SHADER, ShaderStage.FRAGMENT).orElseThrow());
    }

    @Test
    void previouslyCapturedSnapshotRemainsStableAfterReload() {
        ShaderSourceRepository repository = new ShaderSourceRepository();
        repository.publish(source("first"));
        ShaderSourceRepository.Snapshot compilationSnapshot = repository.snapshot();

        repository.publish(source("second"));

        assertEquals(1L, compilationSnapshot.generation());
        assertEquals("first", compilationSnapshot.find(SHADER, ShaderStage.FRAGMENT).orElseThrow());
        assertEquals(2L, repository.snapshot().generation());
        assertEquals("second", repository.snapshot().find(SHADER, ShaderStage.FRAGMENT).orElseThrow());
    }

    @Test
    void rejectsNullWithoutReplacingCurrentSnapshot() {
        ShaderSourceRepository repository = new ShaderSourceRepository();
        ShaderSourceRepository.Snapshot before = repository.snapshot();

        assertThrows(NullPointerException.class, () -> repository.publish(null));
        assertSame(before, repository.snapshot());
    }

    private static ShaderSourceMap source(String text) {
        return ShaderSourceMap.builder()
                .shader(SHADER, ShaderStage.FRAGMENT, text)
                .build();
    }
}
