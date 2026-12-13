package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ShaderProgramRegistryTest {
    @Test
    void registersProgramsAndReloadsThemInStableOrder() {
        ShaderProgramRegistry registry = new ShaderProgramRegistry();
        ShaderResourceId second = new ShaderResourceId("demo", "z");
        ShaderResourceId first = new ShaderResourceId("demo", "a");
        AtomicInteger reloads = new AtomicInteger();

        registry.register(second, ignored -> {
            reloads.incrementAndGet();
            return CompletableFuture.completedFuture(
                    new ShaderPipelineReloader.ReloadResult(true, List.of()));
        });
        registry.register(first, ignored -> {
            reloads.incrementAndGet();
            return CompletableFuture.completedFuture(
                    new ShaderPipelineReloader.ReloadResult(true, List.of()));
        });

        assertEquals(List.of(first, second), registry.programIds());
        ShaderProgramRegistry.ReloadBatch batch = registry.reloadAll().join();

        assertEquals(2, reloads.get());
        assertEquals(List.of(first, second), batch.outcomes().stream()
                .map(ShaderProgramRegistry.ReloadOutcome::programId).toList());
        assertEquals(2, batch.publishedCount());
        assertEquals(0, batch.failedCount());
    }

    @Test
    void rejectsDuplicateIdsAndRegistrationAfterClose() {
        ShaderProgramRegistry registry = new ShaderProgramRegistry();
        ShaderResourceId id = new ShaderResourceId("demo", "post");
        var reload = (java.util.function.Function<ShaderResourceId,
                CompletableFuture<ShaderPipelineReloader.ReloadResult>>) ignored ->
                CompletableFuture.completedFuture(
                        new ShaderPipelineReloader.ReloadResult(true, List.of()));

        registry.register(id, reload);
        assertThrows(IllegalArgumentException.class, () -> registry.register(id, reload));

        registry.close();
        assertThrows(IllegalStateException.class, () -> registry.register(id, reload));
        assertThrows(IllegalStateException.class, registry::programIds);
        assertThrows(IllegalStateException.class, registry::reloadAll);
    }

    @Test
    void registrationHandleCannotRemoveReplacementAndCloseIsIdempotent() {
        ShaderProgramRegistry registry = new ShaderProgramRegistry();
        ShaderResourceId id = new ShaderResourceId("demo", "replace");
        var reload = (java.util.function.Function<ShaderResourceId,
                CompletableFuture<ShaderPipelineReloader.ReloadResult>>) ignored ->
                CompletableFuture.completedFuture(
                        new ShaderPipelineReloader.ReloadResult(true, List.of()));

        var original = registry.register(id, reload);
        original.close();
        var replacement = registry.register(id, reload);
        original.close();

        assertEquals(List.of(id), registry.programIds());
        replacement.close();
        replacement.close();
        assertTrue(registry.programIds().isEmpty());
    }

    @Test
    void recordsSynchronousAndAsynchronousFailuresWithoutStoppingBatch() {
        ShaderProgramRegistry registry = new ShaderProgramRegistry();
        ShaderResourceId syncFailure = new ShaderResourceId("demo", "sync_failure");
        ShaderResourceId asyncFailure = new ShaderResourceId("demo", "async_failure");
        ShaderResourceId success = new ShaderResourceId("demo", "success");

        registry.register(syncFailure, ignored -> {
            throw new IllegalStateException("synchronous failure");
        });
        registry.register(asyncFailure, ignored ->
                CompletableFuture.failedFuture(new IllegalArgumentException("asynchronous failure")));
        registry.register(success, ignored -> CompletableFuture.completedFuture(
                new ShaderPipelineReloader.ReloadResult(true, List.of())));

        ShaderProgramRegistry.ReloadBatch batch = registry.reloadAll().join();

        assertEquals(3, batch.outcomes().size());
        assertEquals(2, batch.failedCount());
        assertEquals(1, batch.publishedCount());
        var byId = batch.outcomes().stream().collect(
                java.util.stream.Collectors.toMap(
                        ShaderProgramRegistry.ReloadOutcome::programId,
                        outcome -> outcome
                ));
        assertTrue(byId.get(syncFailure).failure().isPresent());
        assertTrue(byId.get(asyncFailure).failure().isPresent());
        assertTrue(byId.get(success).result().orElseThrow().published());
    }

    @Test
    void nullReloadResultIsRecordedAsFailureWithoutFailingBatch() {
        ShaderProgramRegistry registry = new ShaderProgramRegistry();
        ShaderResourceId nullResult = new ShaderResourceId("demo", "null_result");
        ShaderResourceId success = new ShaderResourceId("demo", "after_null");

        registry.register(nullResult, ignored -> CompletableFuture.completedFuture(null));
        registry.register(success, ignored -> CompletableFuture.completedFuture(
                new ShaderPipelineReloader.ReloadResult(true, List.of())));

        ShaderProgramRegistry.ReloadBatch batch = registry.reloadAll().join();

        assertEquals(2, batch.outcomes().size());
        assertEquals(1, batch.failedCount());
        assertEquals(1, batch.publishedCount());
        var failed = batch.outcomes().stream()
                .filter(outcome -> outcome.programId().equals(nullResult))
                .findFirst().orElseThrow();
        assertInstanceOf(NullPointerException.class, failed.failure().orElseThrow());
    }

    @Test
    void preprocessingFailureIsCountedAsFailedOutcome() {
        ShaderProgramRegistry registry = new ShaderProgramRegistry();
        ShaderResourceId id = new ShaderResourceId("demo", "invalid");
        registry.register(id, ignored -> CompletableFuture.completedFuture(
                new ShaderPipelineReloader.ReloadResult(false, List.of(
                        new ShaderProgramPreprocessor.Diagnostic(
                                ShaderProgramPreprocessor.Code.MISSING_STAGE,
                                dev.chunkover.shandy.api.ShaderStage.VERTEX,
                                id,
                                java.util.Optional.empty()
                        )
                ))));

        ShaderProgramRegistry.ReloadBatch batch = registry.reloadAll().join();
        assertEquals(1, batch.failedCount());
        assertEquals(0, batch.publishedCount());
    }
}
