package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.BufferResourceDescriptor;
import dev.chunkover.shandy.api.VersionedBufferGraph;
import dev.chunkover.shandy.api.VersionedBufferGraphCompiler;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class BufferGraphExecutorTest {
    @Test
    void resolvesTypedSlotsAndRetainsExternalLeaseUntilScopeCloses() {
        var descriptor = new BufferResourceDescriptor("test:uniform", 128, 16,
                Set.of(BufferResourceDescriptor.Usage.UNIFORM),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var pass = new VersionedBufferGraph.Pass("test:consume", VersionedBufferGraph.PassKind.GRAPHICS,
                List.of(new VersionedBufferGraph.InputSlot("constants",
                        new VersionedBufferGraph.BufferVersion("test:uniform", 0),
                        VersionedBufferGraph.ReadAccess.UNIFORM)), List.of());
        var graph = VersionedBufferGraphCompiler.compile(
                new VersionedBufferGraph(List.of(descriptor), List.of(pass)));
        var registry = new ResourceRegistry<Object>();
        var value = new Object();
        AtomicInteger destroyed = new AtomicInteger();
        var handle = registry.register("test:uniform", ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT, value, destroyed::incrementAndGet);
        AtomicInteger calls = new AtomicInteger();

        var scope = BufferGraphExecutor.executeScoped(graph, null,
                (version, requested) -> {
                    assertEquals("test:uniform", version.resourceId());
                    assertEquals(descriptor, requested);
                    return registry.acquire(handle);
                },
                context -> {
                    calls.incrementAndGet();
                    assertSame(value, context.input("constants").value());
                    assertEquals(VersionedBufferGraph.ReadAccess.UNIFORM,
                            context.pass().inputs().getFirst().access());
                });
        assertEquals(1, calls.get());
        assertEquals(1, scope.result().executedPasses());
        registry.unregister(handle);
        assertEquals(0, registry.registeredCount());
        assertEquals(0, destroyed.get());
        scope.close();
        assertThrows(IllegalStateException.class, () -> scope.result());
        assertEquals(1, destroyed.get());
        registry.close();
    }

    @Test
    void closesAcquiredLeasesWhenPassRecordingFails() {
        var descriptor = new BufferResourceDescriptor("test:uniform", 128, 16,
                Set.of(BufferResourceDescriptor.Usage.UNIFORM),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var pass = new VersionedBufferGraph.Pass("test:consume", VersionedBufferGraph.PassKind.GRAPHICS,
                List.of(new VersionedBufferGraph.InputSlot("constants",
                        new VersionedBufferGraph.BufferVersion("test:uniform", 0),
                        VersionedBufferGraph.ReadAccess.UNIFORM)), List.of());
        var graph = VersionedBufferGraphCompiler.compile(
                new VersionedBufferGraph(List.of(descriptor), List.of(pass)));
        var registry = new ResourceRegistry<Object>();
        var handle = registry.register("test:uniform", ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT, new Object(), () -> {});
        assertThrows(IllegalStateException.class, () -> BufferGraphExecutor.executeScoped(
                graph, null, (version, requested) -> registry.acquire(handle),
                context -> { throw new IllegalStateException("recording failed"); }));
        registry.unregister(handle);
        assertEquals(0, registry.registeredCount());
        registry.close();
    }
}
