package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

class ShaderProgramRuntimeManagerTest {
    @Test
    void ownsRuntimeAndRemovesItsReloadRegistrationOnClose() {
        ShaderProgramRegistry registry = new ShaderProgramRegistry();
        ShaderProgramRuntimeManager<FakePipeline> manager = new ShaderProgramRuntimeManager<>(registry);
        ShaderSourceRepository sources = new ShaderSourceRepository();
        ShaderResourceId id = new ShaderResourceId("demo", "post/outline");

        ShaderPipelineRuntime<FakePipeline> runtime = new ShaderPipelineRuntime<>(
                sources,
                Runnable::run,
                Runnable::run,
                ignored -> CompletableFuture.completedFuture(Optional.empty())
        );

        manager.register(id, runtime);
        assertEquals(java.util.List.of(id), manager.programIds());
        assertEquals(java.util.List.of(id), registry.programIds());
        assertTrue(manager.tryAcquire(id).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> manager.tryAcquire(
                new ShaderResourceId("demo", "post/missing")));

        manager.close();
        manager.close();

        assertTrue(managerClosed(manager));
        assertTrue(registry.programIds().isEmpty());
        assertThrows(IllegalStateException.class, manager::programIds);
        assertThrows(IllegalStateException.class, () -> runtime.generation());
        sources.close();
        registry.close();
    }

    @Test
    void exposesPipelineLeaseAfterSuccessfulManagedReload() {
        ShaderProgramRegistry registry = new ShaderProgramRegistry();
        ShaderProgramRuntimeManager<FakePipeline> manager = new ShaderProgramRuntimeManager<>(registry);
        ShaderSourceRepository sources = new ShaderSourceRepository();
        ShaderResourceId id = new ShaderResourceId("demo", "post/compiled");
        sources.publish(ShaderSourceMap.builder()
                .shader(id, dev.chunkover.shandy.api.ShaderStage.VERTEX, "#version 150\\nvoid main() {}")
                .shader(id, dev.chunkover.shandy.api.ShaderStage.FRAGMENT, "#version 150\\nout vec4 color; void main() { color = vec4(1.0); }")
                .build());

        manager.register(id, new ShaderPipelineRuntime<>(
                sources,
                Runnable::run,
                Runnable::run,
                ignored -> CompletableFuture.completedFuture(Optional.of(new FakePipeline()))
        ));

        assertTrue(manager.tryAcquire(id).isEmpty());
        ShaderProgramRegistry.ReloadBatch batch = manager.reloadAll().join();
        assertEquals(1, batch.publishedCount());
        assertEquals(0, batch.failedCount());

        try (PipelineCache.Lease<FakePipeline> lease = manager.tryAcquire(id).orElseThrow()) {
            assertNotNull(lease.value());
            assertEquals(1L, lease.generation());
        }

        manager.close();
        sources.close();
        registry.close();
    }

    @Test
    void unregisterRetiresRuntimeAndRemovesResourceReloadRegistration() {
        ShaderProgramRegistry registry = new ShaderProgramRegistry();
        ShaderProgramRuntimeManager<FakePipeline> manager = new ShaderProgramRuntimeManager<>(registry);
        ShaderSourceRepository sources = new ShaderSourceRepository();
        ShaderResourceId id = new ShaderResourceId("demo", "post/temporary");
        ShaderPipelineRuntime<FakePipeline> runtime = runtime(sources);

        manager.register(id, runtime);
        assertEquals(java.util.List.of(id), registry.programIds());
        assertTrue(manager.unregister(id));
        assertFalse(manager.unregister(id));
        assertTrue(manager.programIds().isEmpty());
        assertTrue(registry.programIds().isEmpty());
        assertThrows(IllegalStateException.class, runtime::generation);

        manager.close();
        sources.close();
        registry.close();
    }

    @Test
    void unregisterDefersPipelineDisposalUntilOutstandingLeaseIsReleased() {
        ShaderProgramRegistry registry = new ShaderProgramRegistry();
        ShaderProgramRuntimeManager<FakePipeline> manager = new ShaderProgramRuntimeManager<>(registry);
        ShaderSourceRepository sources = new ShaderSourceRepository();
        ShaderResourceId id = new ShaderResourceId("demo", "post/leased");
        FakePipeline compiled = new FakePipeline();

        sources.publish(ShaderSourceMap.builder()
                .shader(id, dev.chunkover.shandy.api.ShaderStage.VERTEX, "#version 150\\nvoid main() {}")
                .shader(id, dev.chunkover.shandy.api.ShaderStage.FRAGMENT,
                        "#version 150\\nout vec4 color; void main() { color = vec4(1.0); }")
                .build());
        manager.register(id, new ShaderPipelineRuntime<>(
                sources, Runnable::run, Runnable::run,
                ignored -> CompletableFuture.completedFuture(Optional.of(compiled))));
        assertEquals(1, manager.reloadAll().join().publishedCount());

        PipelineCache.Lease<FakePipeline> lease = manager.tryAcquire(id).orElseThrow();
        assertSame(compiled, lease.value());
        assertTrue(manager.unregister(id));
        assertEquals(0, compiled.closeCount);
        assertTrue(registry.programIds().isEmpty());

        lease.close();
        assertEquals(1, compiled.closeCount);
        manager.close();
        sources.close();
        registry.close();
    }

    @Test
    void unregisterDoesNotRemoveAnotherProgramsRuntime() {
        ShaderProgramRegistry registry = new ShaderProgramRegistry();
        ShaderProgramRuntimeManager<FakePipeline> manager = new ShaderProgramRuntimeManager<>(registry);
        ShaderSourceRepository sources = new ShaderSourceRepository();
        ShaderResourceId firstId = new ShaderResourceId("demo", "post/first");
        ShaderResourceId secondId = new ShaderResourceId("demo", "post/second");
        manager.register(firstId, runtime(sources));
        manager.register(secondId, runtime(sources));

        assertTrue(manager.unregister(firstId));
        assertEquals(java.util.List.of(secondId), manager.programIds());
        assertEquals(java.util.List.of(secondId), registry.programIds());

        manager.close();
        sources.close();
        registry.close();
    }

    @Test
    void rejectsDuplicateRuntimeAndRegistrationAfterClose() {
        ShaderProgramRegistry registry = new ShaderProgramRegistry();
        ShaderProgramRuntimeManager<FakePipeline> manager = new ShaderProgramRuntimeManager<>(registry);
        ShaderSourceRepository sources = new ShaderSourceRepository();
        ShaderResourceId id = new ShaderResourceId("demo", "post/duplicate");

        ShaderPipelineRuntime<FakePipeline> first = runtime(sources);
        ShaderPipelineRuntime<FakePipeline> second = runtime(sources);
        manager.register(id, first);

        assertThrows(IllegalArgumentException.class, () -> manager.register(id, second));
        second.close();
        manager.close();
        assertThrows(IllegalStateException.class, () -> manager.register(id, runtime(sources)));
        sources.close();
        registry.close();
    }

    private static ShaderPipelineRuntime<FakePipeline> runtime(ShaderSourceRepository sources) {
        return new ShaderPipelineRuntime<>(
                sources, Runnable::run, Runnable::run,
                ignored -> CompletableFuture.completedFuture(Optional.empty()));
    }

    private static boolean managerClosed(ShaderProgramRuntimeManager<?> manager) {
        try {
            manager.programIds();
            return false;
        } catch (IllegalStateException expected) {
            return true;
        }
    }

    private static final class FakePipeline implements AutoCloseable {
        private int closeCount;
        @Override
        public void close() { closeCount++; }
    }
}
