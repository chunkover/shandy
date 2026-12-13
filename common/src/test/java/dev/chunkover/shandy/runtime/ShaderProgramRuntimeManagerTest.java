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
        @Override
        public void close() {
        }
    }
}
