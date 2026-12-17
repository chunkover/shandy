package dev.chunkover.shandy.api;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class BufferBarrierPlannerTest {
    @Test
    void plansComputeStorageWriteToStorageReadBarrier() {
        var data = new BufferResourceDescriptor("test:data", 4096, 16,
                Set.of(BufferResourceDescriptor.Usage.STORAGE),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var write = new VersionedBufferGraph.Pass("test:write", VersionedBufferGraph.PassKind.COMPUTE,
                List.of(),
                List.of(new VersionedBufferGraph.OutputSlot("output",
                        new VersionedBufferGraph.BufferVersion("test:data", 1),
                        VersionedBufferGraph.WriteAccess.STORAGE)));
        var read = new VersionedBufferGraph.Pass("test:read", VersionedBufferGraph.PassKind.COMPUTE,
                List.of(new VersionedBufferGraph.InputSlot("input",
                        new VersionedBufferGraph.BufferVersion("test:data", 1),
                        VersionedBufferGraph.ReadAccess.STORAGE)),
                List.of());

        var compiled = VersionedBufferGraphCompiler.compile(
                new VersionedBufferGraph(List.of(data), List.of(read, write)));
        var plan = BufferBarrierPlanner.plan(compiled);

        assertEquals(1, plan.barriers().size());
        var barrier = plan.beforePass("test:read").getFirst();
        assertEquals(new VersionedBufferGraph.BufferVersion("test:data", 1), barrier.resource());
        assertEquals("test:write", barrier.producerPass());
        assertEquals(BufferBarrierPlanner.PipelineStage.COMPUTE_SHADER, barrier.sourceStage());
        assertEquals(BufferBarrierPlanner.Access.SHADER_WRITE, barrier.sourceAccess());
        assertEquals(List.of(BufferBarrierPlanner.PipelineStage.COMPUTE_SHADER), barrier.destinationStages());
        assertEquals(BufferBarrierPlanner.Access.SHADER_READ, barrier.destinationAccess());
    }

    @Test
    void plansTransferWriteToUniformReadBarrier() {
        var source = new BufferResourceDescriptor("test:source", 1024, 16,
                Set.of(BufferResourceDescriptor.Usage.COPY_SOURCE),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var destination = new BufferResourceDescriptor("test:destination", 1024, 16,
                Set.of(BufferResourceDescriptor.Usage.COPY_DESTINATION,
                        BufferResourceDescriptor.Usage.UNIFORM),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var copy = new VersionedBufferGraph.Pass("test:copy", VersionedBufferGraph.PassKind.TRANSFER,
                List.of(new VersionedBufferGraph.InputSlot("source",
                        new VersionedBufferGraph.BufferVersion("test:source", 0),
                        VersionedBufferGraph.ReadAccess.COPY_SOURCE)),
                List.of(new VersionedBufferGraph.OutputSlot("destination",
                        new VersionedBufferGraph.BufferVersion("test:destination", 1),
                        VersionedBufferGraph.WriteAccess.COPY_DESTINATION)));
        var consume = new VersionedBufferGraph.Pass("test:consume", VersionedBufferGraph.PassKind.GRAPHICS,
                List.of(new VersionedBufferGraph.InputSlot("uniform",
                        new VersionedBufferGraph.BufferVersion("test:destination", 1),
                        VersionedBufferGraph.ReadAccess.UNIFORM)),
                List.of());

        var compiled = VersionedBufferGraphCompiler.compile(
                new VersionedBufferGraph(List.of(source, destination), List.of(consume, copy)));
        var barrier = BufferBarrierPlanner.plan(compiled).beforePass("test:consume").getFirst();

        assertEquals(BufferBarrierPlanner.PipelineStage.TRANSFER, barrier.sourceStage());
        assertEquals(BufferBarrierPlanner.Access.TRANSFER_WRITE, barrier.sourceAccess());
        assertEquals(List.of(BufferBarrierPlanner.PipelineStage.VERTEX_SHADER,
                BufferBarrierPlanner.PipelineStage.FRAGMENT_SHADER), barrier.destinationStages());
        assertEquals(BufferBarrierPlanner.Access.UNIFORM_READ, barrier.destinationAccess());
    }

    @Test
    void doesNotInventProducerStateForExternallySeededVersionZero() {
        var external = new BufferResourceDescriptor("test:external", 1024, 16,
                Set.of(BufferResourceDescriptor.Usage.UNIFORM),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var read = new VersionedBufferGraph.Pass("test:read", VersionedBufferGraph.PassKind.GRAPHICS,
                List.of(new VersionedBufferGraph.InputSlot("uniform",
                        new VersionedBufferGraph.BufferVersion("test:external", 0),
                        VersionedBufferGraph.ReadAccess.UNIFORM)),
                List.of());
        var compiled = VersionedBufferGraphCompiler.compile(
                new VersionedBufferGraph(List.of(external), List.of(read)));

        assertTrue(BufferBarrierPlanner.plan(compiled).barriers().isEmpty());
    }
}
