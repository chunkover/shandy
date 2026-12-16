package dev.chunkover.shandy.api;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class BufferLifetimePlannerTest {
    private static BufferResourceDescriptor transientBuffer(String id) {
        return new BufferResourceDescriptor(id, 2048, 16,
                Set.of(BufferResourceDescriptor.Usage.COPY_SOURCE,
                        BufferResourceDescriptor.Usage.COPY_DESTINATION),
                BufferResourceDescriptor.Lifetime.TRANSIENT);
    }

    private static VersionedBufferGraph.Pass pass(String id, String input, int inputVersion,
            String output, int outputVersion) {
        return new VersionedBufferGraph.Pass(id, VersionedBufferGraph.PassKind.TRANSFER,
                List.of(new VersionedBufferGraph.InputSlot("source",
                        new VersionedBufferGraph.BufferVersion(input, inputVersion),
                        VersionedBufferGraph.ReadAccess.COPY_SOURCE)),
                List.of(new VersionedBufferGraph.OutputSlot("target",
                        new VersionedBufferGraph.BufferVersion(output, outputVersion),
                        VersionedBufferGraph.WriteAccess.COPY_DESTINATION)));
    }

    @Test
    void aliasesNonOverlappingCompatibleTransientBuffers() {
        var a = transientBuffer("test:a");
        var b = transientBuffer("test:b");
        var external = new BufferResourceDescriptor("test:external", 2048, 16,
                Set.of(BufferResourceDescriptor.Usage.COPY_SOURCE),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var first = new VersionedBufferGraph.Pass("test:first", VersionedBufferGraph.PassKind.TRANSFER,
                List.of(new VersionedBufferGraph.InputSlot("source",
                        new VersionedBufferGraph.BufferVersion("test:external", 0),
                        VersionedBufferGraph.ReadAccess.COPY_SOURCE)),
                List.of(new VersionedBufferGraph.OutputSlot("target",
                        new VersionedBufferGraph.BufferVersion("test:a", 1),
                        VersionedBufferGraph.WriteAccess.COPY_DESTINATION)));
        var consumeA = new VersionedBufferGraph.Pass("test:consume_a", VersionedBufferGraph.PassKind.TRANSFER,
                List.of(new VersionedBufferGraph.InputSlot("source",
                        new VersionedBufferGraph.BufferVersion("test:a", 1),
                        VersionedBufferGraph.ReadAccess.COPY_SOURCE)), List.of());
        var produceB = new VersionedBufferGraph.Pass("test:produce_b", VersionedBufferGraph.PassKind.TRANSFER,
                List.of(new VersionedBufferGraph.InputSlot("source",
                        new VersionedBufferGraph.BufferVersion("test:external", 0),
                        VersionedBufferGraph.ReadAccess.COPY_SOURCE)),
                List.of(new VersionedBufferGraph.OutputSlot("target",
                        new VersionedBufferGraph.BufferVersion("test:b", 1),
                        VersionedBufferGraph.WriteAccess.COPY_DESTINATION)));
        var consumeB = new VersionedBufferGraph.Pass("test:consume_b", VersionedBufferGraph.PassKind.TRANSFER,
                List.of(new VersionedBufferGraph.InputSlot("source",
                        new VersionedBufferGraph.BufferVersion("test:b", 1),
                        VersionedBufferGraph.ReadAccess.COPY_SOURCE)), List.of());
        var compiled = VersionedBufferGraphCompiler.compile(
                new VersionedBufferGraph(List.of(a, b, external), List.of(consumeB, produceB, consumeA, first)));
        var plan = BufferLifetimePlanner.plan(compiled);
        assertEquals(1, plan.allocations().size());
        assertEquals(plan.assignments().get(new VersionedBufferGraph.BufferVersion("test:a", 1)),
                plan.assignments().get(new VersionedBufferGraph.BufferVersion("test:b", 1)));
    }

    @Test
    void doesNotAliasOverlappingOrIncompatibleBuffers() {
        var a = transientBuffer("test:a");
        var b = new BufferResourceDescriptor("test:b", 4096, 16,
                a.usages(), BufferResourceDescriptor.Lifetime.TRANSIENT);
        var external = new BufferResourceDescriptor("test:external", 2048, 16,
                Set.of(BufferResourceDescriptor.Usage.COPY_SOURCE),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var first = new VersionedBufferGraph.Pass("test:first", VersionedBufferGraph.PassKind.TRANSFER,
                List.of(new VersionedBufferGraph.InputSlot("source",
                        new VersionedBufferGraph.BufferVersion("test:external", 0),
                        VersionedBufferGraph.ReadAccess.COPY_SOURCE)),
                List.of(new VersionedBufferGraph.OutputSlot("a",
                        new VersionedBufferGraph.BufferVersion("test:a", 1),
                        VersionedBufferGraph.WriteAccess.COPY_DESTINATION),
                        new VersionedBufferGraph.OutputSlot("b",
                                new VersionedBufferGraph.BufferVersion("test:b", 1),
                                VersionedBufferGraph.WriteAccess.COPY_DESTINATION)));
        var consume = new VersionedBufferGraph.Pass("test:consume", VersionedBufferGraph.PassKind.TRANSFER,
                List.of(new VersionedBufferGraph.InputSlot("a",
                                new VersionedBufferGraph.BufferVersion("test:a", 1),
                                VersionedBufferGraph.ReadAccess.COPY_SOURCE),
                        new VersionedBufferGraph.InputSlot("b",
                                new VersionedBufferGraph.BufferVersion("test:b", 1),
                                VersionedBufferGraph.ReadAccess.COPY_SOURCE)), List.of());
        var compiled = VersionedBufferGraphCompiler.compile(
                new VersionedBufferGraph(List.of(a, b, external), List.of(consume, first)));
        var plan = BufferLifetimePlanner.plan(compiled);
        assertEquals(2, plan.allocations().size());
    }
}
