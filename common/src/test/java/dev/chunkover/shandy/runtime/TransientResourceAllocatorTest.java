package dev.chunkover.shandy.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.chunkover.shandy.api.RenderResourceDescriptor;
import dev.chunkover.shandy.api.TransientResourcePlanner;
import dev.chunkover.shandy.api.VersionedRenderGraph;
import dev.chunkover.shandy.api.VersionedRenderGraphCompiler;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TransientResourceAllocatorTest {
    private static final VersionedRenderGraph.SlotType COLOR =
            VersionedRenderGraph.SlotType.anyColor();

    private static RenderResourceDescriptor resource(String id,
            RenderResourceDescriptor.Ownership ownership) {
        return new RenderResourceDescriptor(id, RenderResourceDescriptor.Format.RGBA8,
                1280, 720, 1,
                Set.of(RenderResourceDescriptor.Usage.SAMPLED,
                        RenderResourceDescriptor.Usage.COLOR_ATTACHMENT), ownership);
    }

    private static VersionedRenderGraph.InputSlot input(String id, int version) {
        return new VersionedRenderGraph.InputSlot("source",
                new VersionedRenderGraph.ResourceVersion(id, version), COLOR);
    }

    private static VersionedRenderGraph.OutputSlot output(String id, int version) {
        return new VersionedRenderGraph.OutputSlot("target",
                new VersionedRenderGraph.ResourceVersion(id, version), COLOR);
    }

    private static TransientResourcePlanner.Plan reusablePlan() {
        var scene = resource("test:scene", RenderResourceDescriptor.Ownership.IMPORTED);
        var first = resource("test:first", RenderResourceDescriptor.Ownership.TRANSIENT);
        var second = resource("test:second", RenderResourceDescriptor.Ownership.TRANSIENT);
        var result = resource("test:result", RenderResourceDescriptor.Ownership.EXPORTED);
        var graph = new VersionedRenderGraph(List.of(scene, first, second, result), List.of(
                new VersionedRenderGraph.Pass("test:a_produce", List.of(input("test:scene", 0)),
                        List.of(output("test:first", 1))),
                new VersionedRenderGraph.Pass("test:b_consume", List.of(input("test:first", 1)),
                        List.of(new VersionedRenderGraph.OutputSlot("target",
                                new VersionedRenderGraph.ResourceVersion("test:result", 1), COLOR))),
                new VersionedRenderGraph.Pass("test:c_produce", List.of(input("test:scene", 0)),
                        List.of(output("test:second", 1)))));
        return TransientResourcePlanner.plan(VersionedRenderGraphCompiler.compile(graph));
    }

    @Test
    void materializesOnePhysicalResourceForAnAliasGroupAndDefersDestroyUntilLeaseCloses() {
        var destroyed = new ArrayList<String>();
        var registry = new ResourceRegistry<String>();
        var allocations = TransientResourceAllocator.allocate(reusablePlan(), registry,
                new TransientResourceAllocator.ResourceFactory<>() {
                    @Override public String create(RenderResourceDescriptor descriptor) {
                        return new String("gpu:" + descriptor.id());
                    }
                    @Override public void destroy(String resource) { destroyed.add(resource); }
                });

        assertEquals(1, allocations.physicalAllocationCount());
        var first = new VersionedRenderGraph.ResourceVersion("test:first", 1);
        var second = new VersionedRenderGraph.ResourceVersion("test:second", 1);
        var lease = allocations.acquire(first);
        try (var secondLease = allocations.acquire(second)) {
            assertSame(lease.value(), secondLease.value());
        }
        allocations.close();

        assertEquals(0, destroyed.size());
        assertEquals("gpu:test:first", lease.value());
        lease.close();
        assertEquals(1, destroyed.size());
        assertThrows(IllegalStateException.class, () -> allocations.acquire(first));
        registry.close();
    }

    @Test
    void mapsInPlaceAttachmentVersionsToOnePhysicalAllocation() {
        var scene = resource("test:scene", RenderResourceDescriptor.Ownership.IMPORTED);
        var depth = new RenderResourceDescriptor("test:depth",
                RenderResourceDescriptor.Format.DEPTH32F, 1280, 720, 1,
                Set.of(RenderResourceDescriptor.Usage.DEPTH_ATTACHMENT),
                RenderResourceDescriptor.Ownership.TRANSIENT);
        var depthType = new VersionedRenderGraph.SlotType(
                Set.of(RenderResourceDescriptor.Format.DEPTH32F), 1280, 720, 1);
        var graph = new VersionedRenderGraph(List.of(scene, depth), List.of(
                new VersionedRenderGraph.Pass("test:a_seed", List.of(input("test:scene", 0)),
                        List.of(new VersionedRenderGraph.OutputSlot("depth",
                                new VersionedRenderGraph.ResourceVersion("test:depth", 1), depthType))),
                new VersionedRenderGraph.Pass("test:b_load", List.of(
                        input("test:scene", 0),
                        new VersionedRenderGraph.InputSlot("previous",
                                new VersionedRenderGraph.ResourceVersion("test:depth", 1), depthType,
                                VersionedRenderGraph.InputAccess.ATTACHMENT_LOAD)),
                        List.of(new VersionedRenderGraph.OutputSlot("depth",
                                new VersionedRenderGraph.ResourceVersion("test:depth", 2), depthType,
                                new VersionedRenderGraph.AttachmentOps(
                                        VersionedRenderGraph.AttachmentLoadOp.LOAD,
                                        VersionedRenderGraph.AttachmentStoreOp.STORE))))));
        var plan = TransientResourcePlanner.plan(VersionedRenderGraphCompiler.compile(graph));
        var registry = new ResourceRegistry<String>();
        var allocations = TransientResourceAllocator.allocate(plan, registry,
                new TransientResourceAllocator.ResourceFactory<>() {
                    @Override public String create(RenderResourceDescriptor descriptor) {
                        return new String("gpu:" + descriptor.id());
                    }
                    @Override public void destroy(String resource) {}
                });
        var previous = new VersionedRenderGraph.ResourceVersion("test:depth", 1);
        var next = new VersionedRenderGraph.ResourceVersion("test:depth", 2);
        try (var previousLease = allocations.acquire(previous);
             var nextLease = allocations.acquire(next)) {
            assertSame(previousLease.value(), nextLease.value());
        }
        allocations.close();
        registry.close();
    }

    @Test
    void rollsBackEarlierAllocationsWhenALaterFactoryCreationFails() {
        var registry = new ResourceRegistry<String>();
        var destroyed = new ArrayList<String>();
        var plan = TransientResourcePlanner.plan(VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(
                        List.of(
                                resource("test:scene", RenderResourceDescriptor.Ownership.IMPORTED),
                                resource("test:first", RenderResourceDescriptor.Ownership.TRANSIENT),
                                new RenderResourceDescriptor("test:second", RenderResourceDescriptor.Format.RGBA16F,
                                        1280, 720, 1,
                                        Set.of(RenderResourceDescriptor.Usage.SAMPLED,
                                                RenderResourceDescriptor.Usage.COLOR_ATTACHMENT),
                                        RenderResourceDescriptor.Ownership.TRANSIENT),
                                resource("test:result", RenderResourceDescriptor.Ownership.EXPORTED)),
                        List.of(
                                new VersionedRenderGraph.Pass("test:a_produce", List.of(input("test:scene", 0)),
                                        List.of(output("test:first", 1))),
                                new VersionedRenderGraph.Pass("test:b_consume", List.of(input("test:first", 1)),
                                        List.of(new VersionedRenderGraph.OutputSlot("target",
                                                new VersionedRenderGraph.ResourceVersion("test:result", 1), COLOR))),
                                new VersionedRenderGraph.Pass("test:c_produce", List.of(input("test:scene", 0)),
                                        List.of(new VersionedRenderGraph.OutputSlot("target",
                                                new VersionedRenderGraph.ResourceVersion("test:second", 1),
                                                new VersionedRenderGraph.SlotType(
                                                        Set.of(RenderResourceDescriptor.Format.RGBA16F), 0, 0, 0))))))));
        var calls = new int[1];
        assertThrows(IllegalStateException.class, () -> TransientResourceAllocator.allocate(plan, registry,
                new TransientResourceAllocator.ResourceFactory<String>() {
                    @Override public String create(RenderResourceDescriptor descriptor) {
                        if (++calls[0] == 2) throw new IllegalStateException("simulated allocation failure");
                        return "first";
                    }
                    @Override public void destroy(String resource) { destroyed.add(resource); }
                }));
        assertEquals(List.of("first"), destroyed);
        assertEquals(0, registry.registeredCount());
        registry.close();
    }
}
