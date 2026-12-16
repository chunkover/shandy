package dev.chunkover.shandy.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TransientResourcePlannerTest {
    private static final VersionedRenderGraph.SlotType COLOR =
            VersionedRenderGraph.SlotType.anyColor();

    private static RenderResourceDescriptor resource(String id,
            RenderResourceDescriptor.Ownership ownership, int width) {
        return new RenderResourceDescriptor(id, RenderResourceDescriptor.Format.RGBA8,
                width, 720, 1,
                Set.of(RenderResourceDescriptor.Usage.SAMPLED,
                        RenderResourceDescriptor.Usage.COLOR_ATTACHMENT),
                ownership);
    }

    private static VersionedRenderGraph.InputSlot input(String name, String id, int version) {
        return new VersionedRenderGraph.InputSlot(name,
                new VersionedRenderGraph.ResourceVersion(id, version), COLOR);
    }

    private static VersionedRenderGraph.OutputSlot output(String name, String id, int version) {
        return new VersionedRenderGraph.OutputSlot(name,
                new VersionedRenderGraph.ResourceVersion(id, version), COLOR);
    }

    @Test
    void reusesCompatibleTransientResourcesWithNonOverlappingLifetimes() {
        var scene = resource("test:scene", RenderResourceDescriptor.Ownership.IMPORTED, 1280);
        var first = resource("test:first", RenderResourceDescriptor.Ownership.TRANSIENT, 1280);
        var second = resource("test:second", RenderResourceDescriptor.Ownership.TRANSIENT, 1280);
        var output = resource("test:output", RenderResourceDescriptor.Ownership.EXPORTED, 1280);
        var graph = new VersionedRenderGraph(List.of(scene, first, second, output), List.of(
                new VersionedRenderGraph.Pass("test:a_produce", List.of(input("src", "test:scene", 0)),
                        List.of(output("dst", "test:first", 1))),
                new VersionedRenderGraph.Pass("test:b_consume", List.of(input("src", "test:first", 1)),
                        List.of(output("dst", "test:output", 1))),
                new VersionedRenderGraph.Pass("test:c_produce", List.of(input("src", "test:scene", 0)),
                        List.of(output("dst", "test:second", 1)))));
        var compiled = VersionedRenderGraphCompiler.compile(graph);
        var plan = TransientResourcePlanner.plan(compiled);

        assertEquals(2, plan.intervals().size());
        assertEquals(1, plan.allocationCount());
        assertEquals(plan.allocationByResource().get(
                        new VersionedRenderGraph.ResourceVersion("test:first", 1)),
                plan.allocationByResource().get(
                        new VersionedRenderGraph.ResourceVersion("test:second", 1)));
        assertTrue(plan.intervals().get(0).lastUse() < plan.intervals().get(1).firstUse());
    }

    @Test
    void doesNotAliasOverlappingTransientLifetimes() {
        var scene = resource("test:scene", RenderResourceDescriptor.Ownership.IMPORTED, 1280);
        var first = resource("test:first", RenderResourceDescriptor.Ownership.TRANSIENT, 1280);
        var second = resource("test:second", RenderResourceDescriptor.Ownership.TRANSIENT, 1280);
        var output = resource("test:output", RenderResourceDescriptor.Ownership.EXPORTED, 1280);
        var graph = new VersionedRenderGraph(List.of(scene, first, second, output), List.of(
                new VersionedRenderGraph.Pass("test:a_produce", List.of(input("src", "test:scene", 0)),
                        List.of(output("dst", "test:first", 1))),
                new VersionedRenderGraph.Pass("test:b_produce", List.of(input("src", "test:scene", 0)),
                        List.of(output("dst", "test:second", 1))),
                new VersionedRenderGraph.Pass("test:c_consume", List.of(
                        input("first", "test:first", 1), input("second", "test:second", 1)),
                        List.of(output("dst", "test:output", 1)))));
        var plan = TransientResourcePlanner.plan(VersionedRenderGraphCompiler.compile(graph));

        assertEquals(2, plan.allocationCount());
        assertFalse(plan.allocationByResource().get(
                        new VersionedRenderGraph.ResourceVersion("test:first", 1))
                .equals(plan.allocationByResource().get(
                        new VersionedRenderGraph.ResourceVersion("test:second", 1))));
    }

    @Test
    void doesNotAliasIncompatibleDescriptors() {
        var scene = resource("test:scene", RenderResourceDescriptor.Ownership.IMPORTED, 1280);
        var first = resource("test:first", RenderResourceDescriptor.Ownership.TRANSIENT, 1280);
        var second = resource("test:second", RenderResourceDescriptor.Ownership.TRANSIENT, 640);
        var outputA = resource("test:output_a", RenderResourceDescriptor.Ownership.EXPORTED, 1280);
        var outputB = resource("test:output_b", RenderResourceDescriptor.Ownership.EXPORTED, 640);
        var graph = new VersionedRenderGraph(List.of(scene, first, second, outputA, outputB), List.of(
                new VersionedRenderGraph.Pass("test:a_produce", List.of(input("src", "test:scene", 0)),
                        List.of(output("dst", "test:first", 1))),
                new VersionedRenderGraph.Pass("test:b_consume", List.of(input("src", "test:first", 1)),
                        List.of(output("dst", "test:output_a", 1))),
                new VersionedRenderGraph.Pass("test:c_produce", List.of(input("src", "test:scene", 0)),
                        List.of(output("dst", "test:second", 1))),
                new VersionedRenderGraph.Pass("test:d_consume", List.of(input("src", "test:second", 1)),
                        List.of(output("dst", "test:output_b", 1)))));
        var plan = TransientResourcePlanner.plan(VersionedRenderGraphCompiler.compile(graph));

        assertEquals(2, plan.allocationCount());
    }

    @Test
    void aliasesTransientDepthVersionsInPlaceForAttachmentLoad() {
        var scene = resource("test:scene", RenderResourceDescriptor.Ownership.IMPORTED, 1280);
        var depth = new RenderResourceDescriptor("test:depth",
                RenderResourceDescriptor.Format.DEPTH32F, 1280, 720, 1,
                Set.of(RenderResourceDescriptor.Usage.DEPTH_ATTACHMENT),
                RenderResourceDescriptor.Ownership.TRANSIENT);
        var depthType = new VersionedRenderGraph.SlotType(
                Set.of(RenderResourceDescriptor.Format.DEPTH32F), 1280, 720, 1);
        var graph = new VersionedRenderGraph(List.of(scene, depth), List.of(
                new VersionedRenderGraph.Pass("test:a_seed", List.of(input("src", "test:scene", 0)),
                        List.of(new VersionedRenderGraph.OutputSlot("depth",
                                new VersionedRenderGraph.ResourceVersion("test:depth", 1), depthType))),
                new VersionedRenderGraph.Pass("test:b_load", List.of(
                        input("src", "test:scene", 0),
                        new VersionedRenderGraph.InputSlot("previous",
                                new VersionedRenderGraph.ResourceVersion("test:depth", 1), depthType,
                                VersionedRenderGraph.InputAccess.ATTACHMENT_LOAD)),
                        List.of(new VersionedRenderGraph.OutputSlot("depth",
                                new VersionedRenderGraph.ResourceVersion("test:depth", 2), depthType,
                                new VersionedRenderGraph.AttachmentOps(
                                        VersionedRenderGraph.AttachmentLoadOp.LOAD,
                                        VersionedRenderGraph.AttachmentStoreOp.STORE))))));
        var plan = TransientResourcePlanner.plan(VersionedRenderGraphCompiler.compile(graph));
        var previous = new VersionedRenderGraph.ResourceVersion("test:depth", 1);
        var next = new VersionedRenderGraph.ResourceVersion("test:depth", 2);

        assertEquals(plan.allocationByResource().get(previous), plan.allocationByResource().get(next));
        assertEquals(previous, plan.inPlacePredecessors().get(next));
        assertEquals(1, plan.allocationCount());
    }

    @Test
    void rejectsInPlaceTransientLoadWhenPreviousVersionHasLaterReaders() {
        var scene = resource("test:scene", RenderResourceDescriptor.Ownership.IMPORTED, 1280);
        var depth = new RenderResourceDescriptor("test:depth",
                RenderResourceDescriptor.Format.DEPTH32F, 1280, 720, 1,
                Set.of(RenderResourceDescriptor.Usage.SAMPLED,
                        RenderResourceDescriptor.Usage.DEPTH_ATTACHMENT),
                RenderResourceDescriptor.Ownership.TRANSIENT);
        var depthType = new VersionedRenderGraph.SlotType(
                Set.of(RenderResourceDescriptor.Format.DEPTH32F), 1280, 720, 1);
        var graph = new VersionedRenderGraph(List.of(scene, depth), List.of(
                new VersionedRenderGraph.Pass("test:a_seed", List.of(input("src", "test:scene", 0)),
                        List.of(new VersionedRenderGraph.OutputSlot("depth",
                                new VersionedRenderGraph.ResourceVersion("test:depth", 1), depthType))),
                new VersionedRenderGraph.Pass("test:b_load", List.of(
                        input("src", "test:scene", 0),
                        new VersionedRenderGraph.InputSlot("previous",
                                new VersionedRenderGraph.ResourceVersion("test:depth", 1), depthType,
                                VersionedRenderGraph.InputAccess.ATTACHMENT_LOAD)),
                        List.of(new VersionedRenderGraph.OutputSlot("depth",
                                new VersionedRenderGraph.ResourceVersion("test:depth", 2), depthType,
                                new VersionedRenderGraph.AttachmentOps(
                                        VersionedRenderGraph.AttachmentLoadOp.LOAD,
                                        VersionedRenderGraph.AttachmentStoreOp.STORE)))),
                new VersionedRenderGraph.Pass("test:z_late_read",
                        List.of(new VersionedRenderGraph.InputSlot("previous",
                                new VersionedRenderGraph.ResourceVersion("test:depth", 1), depthType,
                                VersionedRenderGraph.InputAccess.SAMPLED)), List.of())));
        var compiled = VersionedRenderGraphCompiler.compile(graph);
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> TransientResourcePlanner.plan(compiled));
    }

    @Test
    void excludesImportedPersistentHistoryAndExportedResources() {
        var scene = resource("test:scene", RenderResourceDescriptor.Ownership.IMPORTED, 1280);
        var persistent = resource("test:persistent", RenderResourceDescriptor.Ownership.PERSISTENT, 1280);
        var history = resource("test:history", RenderResourceDescriptor.Ownership.HISTORY, 1280);
        var exported = resource("test:exported", RenderResourceDescriptor.Ownership.EXPORTED, 1280);
        var transientResource = resource("test:transient", RenderResourceDescriptor.Ownership.TRANSIENT, 1280);
        var graph = new VersionedRenderGraph(List.of(scene, persistent, history, exported, transientResource), List.of(
                new VersionedRenderGraph.Pass("test:produce", List.of(input("src", "test:scene", 0)),
                        List.of(output("dst", "test:transient", 1))),
                new VersionedRenderGraph.Pass("test:consume", List.of(input("src", "test:transient", 1)),
                        List.of(output("dst", "test:exported", 1)))));
        var plan = TransientResourcePlanner.plan(VersionedRenderGraphCompiler.compile(graph));

        assertEquals(1, plan.allocationCount());
        assertEquals(Set.of(new VersionedRenderGraph.ResourceVersion("test:transient", 1)),
                plan.allocations().get(0).resources().stream().collect(java.util.stream.Collectors.toSet()));
    }
}
