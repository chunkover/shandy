package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.BufferResourceDescriptor;
import dev.chunkover.shandy.api.VersionedBufferGraph;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class BufferGraphRuntimeTest {
    @Test
    void preparesTypedBufferGraphAndReportsCapabilities() {
        var input = new BufferResourceDescriptor("test:input", 256, 16,
                Set.of(BufferResourceDescriptor.Usage.UNIFORM),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var graph = new VersionedBufferGraph(List.of(input), List.of(
                new VersionedBufferGraph.Pass("test:read", VersionedBufferGraph.PassKind.GRAPHICS,
                        List.of(new VersionedBufferGraph.InputSlot("uniform",
                                new VersionedBufferGraph.BufferVersion("test:input", 0),
                                VersionedBufferGraph.ReadAccess.UNIFORM)), List.of())));
        var prepared = BufferGraphRuntime.prepare(graph);
        assertEquals(Set.of(RenderCapability.BUFFER_RESOURCES), prepared.requiredCapabilities());
        assertEquals(1, prepared.compiled().orderedPasses().size());
        assertTrue(prepared.allocationPlan().allocations().isEmpty());
    }

    @Test
    void storageBufferAllocationDoesNotClaimComputeOrShaderBindingSupport() {
        var storage = new BufferResourceDescriptor("test:storage", 1024, 16,
                Set.of(BufferResourceDescriptor.Usage.STORAGE),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var prepared = BufferGraphRuntime.prepare(new VersionedBufferGraph(List.of(storage), List.of()));
        assertEquals(Set.of(RenderCapability.BUFFER_RESOURCES, RenderCapability.STORAGE_BUFFER_RESOURCES),
                prepared.requiredCapabilities());
    }

    @Test
    void computeGraphRequiresComputeAndStorageCapabilities() {
        var storage = new BufferResourceDescriptor("test:storage", 1024, 16,
                Set.of(BufferResourceDescriptor.Usage.STORAGE),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var graph = new VersionedBufferGraph(List.of(storage), List.of(
                new VersionedBufferGraph.Pass("test:compute", VersionedBufferGraph.PassKind.COMPUTE,
                        List.of(new VersionedBufferGraph.InputSlot("source",
                                new VersionedBufferGraph.BufferVersion("test:storage", 0),
                                VersionedBufferGraph.ReadAccess.STORAGE)),
                        List.of(new VersionedBufferGraph.OutputSlot("target",
                                new VersionedBufferGraph.BufferVersion("test:storage", 1),
                                VersionedBufferGraph.WriteAccess.STORAGE)))));
        var prepared = BufferGraphRuntime.prepare(graph);
        assertEquals(Set.of(RenderCapability.BUFFER_RESOURCES, RenderCapability.STORAGE_BUFFER_RESOURCES,
                RenderCapability.STORAGE_RESOURCES, RenderCapability.COMPUTE_PASSES), prepared.requiredCapabilities());
    }
}
