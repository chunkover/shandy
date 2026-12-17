package dev.chunkover.shandy.api;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TextureBarrierPlannerTest {
    @Test
    void plansColorAttachmentWriteToSampledReadAndLayoutTransition() {
        var color = new RenderResourceDescriptor("test:color", RenderResourceDescriptor.Format.RGBA8,
                64, 64, 1,
                Set.of(RenderResourceDescriptor.Usage.COLOR_ATTACHMENT, RenderResourceDescriptor.Usage.SAMPLED),
                RenderResourceDescriptor.Ownership.PERSISTENT);
        var write = new VersionedRenderGraph.Pass("test:write", List.of(), List.of(
                new VersionedRenderGraph.OutputSlot("color",
                        new VersionedRenderGraph.ResourceVersion("test:color", 1),
                        VersionedRenderGraph.SlotType.anyColor())));
        var read = new VersionedRenderGraph.Pass("test:read", List.of(
                new VersionedRenderGraph.InputSlot("color",
                        new VersionedRenderGraph.ResourceVersion("test:color", 1),
                        VersionedRenderGraph.SlotType.anyColor())), List.of());

        var compiled = VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(color), List.of(read, write)));
        var barrier = TextureBarrierPlanner.plan(compiled).beforePass("test:read").getFirst();

        assertEquals("test:write", barrier.producerPass());
        assertEquals(List.of(TextureBarrierPlanner.PipelineStage.COLOR_ATTACHMENT_OUTPUT),
                barrier.sourceStages());
        assertEquals(TextureBarrierPlanner.Access.COLOR_ATTACHMENT_WRITE.bit(), barrier.sourceAccess());
        assertEquals(TextureBarrierPlanner.Layout.COLOR_ATTACHMENT_OPTIMAL, barrier.oldLayout());
        assertEquals(List.of(TextureBarrierPlanner.PipelineStage.VERTEX_SHADER,
                TextureBarrierPlanner.PipelineStage.FRAGMENT_SHADER), barrier.destinationStages());
        assertEquals(TextureBarrierPlanner.Access.SHADER_READ.bit(), barrier.destinationAccess());
        assertEquals(TextureBarrierPlanner.Layout.SHADER_READ_ONLY_OPTIMAL, barrier.newLayout());
        assertTrue(barrier.changesLayout());
    }

    @Test
    void plansDepthAttachmentLoadDependencyWithoutChangingLayout() {
        var depth = new RenderResourceDescriptor("test:depth", RenderResourceDescriptor.Format.DEPTH32F,
                64, 64, 1, Set.of(RenderResourceDescriptor.Usage.DEPTH_ATTACHMENT),
                RenderResourceDescriptor.Ownership.PERSISTENT);
        var produce = new VersionedRenderGraph.Pass("test:produce_depth", List.of(), List.of(
                new VersionedRenderGraph.OutputSlot("depth",
                        new VersionedRenderGraph.ResourceVersion("test:depth", 1),
                        new VersionedRenderGraph.SlotType(Set.of(RenderResourceDescriptor.Format.DEPTH32F), 64, 64, 1))));
        var load = new VersionedRenderGraph.Pass("test:load_depth", List.of(
                new VersionedRenderGraph.InputSlot("previous",
                        new VersionedRenderGraph.ResourceVersion("test:depth", 1),
                        new VersionedRenderGraph.SlotType(Set.of(RenderResourceDescriptor.Format.DEPTH32F), 64, 64, 1),
                        VersionedRenderGraph.InputAccess.ATTACHMENT_LOAD)), List.of(
                new VersionedRenderGraph.OutputSlot("next",
                        new VersionedRenderGraph.ResourceVersion("test:depth", 2),
                        new VersionedRenderGraph.SlotType(Set.of(RenderResourceDescriptor.Format.DEPTH32F), 64, 64, 1),
                        new VersionedRenderGraph.AttachmentOps(VersionedRenderGraph.AttachmentLoadOp.LOAD,
                                VersionedRenderGraph.AttachmentStoreOp.STORE))));

        var compiled = VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(depth), List.of(load, produce)));
        var barrier = TextureBarrierPlanner.plan(compiled).beforePass("test:load_depth").getFirst();

        assertEquals(TextureBarrierPlanner.Layout.DEPTH_STENCIL_ATTACHMENT_OPTIMAL, barrier.oldLayout());
        assertEquals(TextureBarrierPlanner.Layout.DEPTH_STENCIL_ATTACHMENT_OPTIMAL, barrier.newLayout());
        assertFalse(barrier.changesLayout());
        assertEquals(TextureBarrierPlanner.Access.DEPTH_STENCIL_ATTACHMENT_READ.bit()
                        | TextureBarrierPlanner.Access.DEPTH_STENCIL_ATTACHMENT_WRITE.bit(),
                barrier.destinationAccess());
    }

    @Test
    void plansComputeStorageWriteToStorageReadInGeneralLayout() {
        var storage = new RenderResourceDescriptor("test:storage", RenderResourceDescriptor.Format.RGBA16F,
                32, 32, 1, Set.of(RenderResourceDescriptor.Usage.STORAGE),
                RenderResourceDescriptor.Ownership.PERSISTENT);
        var write = new VersionedRenderGraph.Pass("test:compute_write", List.of(), List.of(
                new VersionedRenderGraph.OutputSlot("output",
                        new VersionedRenderGraph.ResourceVersion("test:storage", 1),
                        VersionedRenderGraph.SlotType.anyColor(),
                        VersionedRenderGraph.AttachmentOps.storageWrite())),
                VersionedRenderGraph.PassKind.COMPUTE);
        var read = new VersionedRenderGraph.Pass("test:compute_read", List.of(
                new VersionedRenderGraph.InputSlot("input",
                        new VersionedRenderGraph.ResourceVersion("test:storage", 1),
                        VersionedRenderGraph.SlotType.anyColor(),
                        VersionedRenderGraph.InputAccess.STORAGE_READ)), List.of(),
                VersionedRenderGraph.PassKind.COMPUTE);

        var compiled = VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(storage), List.of(read, write)));
        var barrier = TextureBarrierPlanner.plan(compiled).beforePass("test:compute_read").getFirst();

        assertEquals(TextureBarrierPlanner.Layout.GENERAL, barrier.oldLayout());
        assertEquals(TextureBarrierPlanner.Layout.GENERAL, barrier.newLayout());
        assertEquals(List.of(TextureBarrierPlanner.PipelineStage.COMPUTE_SHADER), barrier.sourceStages());
        assertEquals(List.of(TextureBarrierPlanner.PipelineStage.COMPUTE_SHADER), barrier.destinationStages());
    }

    @Test
    void tracksLayoutAcrossMultipleConsumersOfOneProducedVersion() {
        var color = new RenderResourceDescriptor("test:shared", RenderResourceDescriptor.Format.RGBA8,
                32, 32, 1,
                Set.of(RenderResourceDescriptor.Usage.COLOR_ATTACHMENT, RenderResourceDescriptor.Usage.SAMPLED),
                RenderResourceDescriptor.Ownership.PERSISTENT);
        var produce = new VersionedRenderGraph.Pass("test:produce", List.of(), List.of(
                new VersionedRenderGraph.OutputSlot("output",
                        new VersionedRenderGraph.ResourceVersion("test:shared", 1),
                        VersionedRenderGraph.SlotType.anyColor())));
        var sample = new VersionedRenderGraph.Pass("test:a_sample", List.of(
                new VersionedRenderGraph.InputSlot("input",
                        new VersionedRenderGraph.ResourceVersion("test:shared", 1),
                        VersionedRenderGraph.SlotType.anyColor())), List.of());
        var load = new VersionedRenderGraph.Pass("test:b_load", List.of(
                new VersionedRenderGraph.InputSlot("previous",
                        new VersionedRenderGraph.ResourceVersion("test:shared", 1),
                        VersionedRenderGraph.SlotType.anyColor(),
                        VersionedRenderGraph.InputAccess.ATTACHMENT_LOAD)), List.of(
                new VersionedRenderGraph.OutputSlot("next",
                        new VersionedRenderGraph.ResourceVersion("test:shared", 2),
                        VersionedRenderGraph.SlotType.anyColor(),
                        new VersionedRenderGraph.AttachmentOps(VersionedRenderGraph.AttachmentLoadOp.LOAD,
                                VersionedRenderGraph.AttachmentStoreOp.STORE))));

        var compiled = VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(color), List.of(load, sample, produce)));
        var plan = TextureBarrierPlanner.plan(compiled);
        var sampleBarrier = plan.beforePass("test:a_sample").getFirst();
        var loadBarrier = plan.beforePass("test:b_load").getFirst();

        assertEquals(TextureBarrierPlanner.Layout.COLOR_ATTACHMENT_OPTIMAL, sampleBarrier.oldLayout());
        assertEquals(TextureBarrierPlanner.Layout.SHADER_READ_ONLY_OPTIMAL, sampleBarrier.newLayout());
        assertEquals(TextureBarrierPlanner.Layout.SHADER_READ_ONLY_OPTIMAL, loadBarrier.oldLayout(),
                "The second consumer must transition from the layout established by the first consumer");
        assertEquals(TextureBarrierPlanner.Layout.COLOR_ATTACHMENT_OPTIMAL, loadBarrier.newLayout());
    }

    @Test
    void transitionsComputeWrittenStorageImageToSampledLayoutForGraphicsConsumer() {
        var storage = new RenderResourceDescriptor("test:compute_output", RenderResourceDescriptor.Format.RGBA16F,
                48, 48, 1,
                Set.of(RenderResourceDescriptor.Usage.STORAGE, RenderResourceDescriptor.Usage.SAMPLED),
                RenderResourceDescriptor.Ownership.PERSISTENT);
        var computeWrite = new VersionedRenderGraph.Pass("test:compute_write", List.of(), List.of(
                new VersionedRenderGraph.OutputSlot("output",
                        new VersionedRenderGraph.ResourceVersion("test:compute_output", 1),
                        VersionedRenderGraph.SlotType.anyColor(),
                        VersionedRenderGraph.AttachmentOps.storageWrite())),
                VersionedRenderGraph.PassKind.COMPUTE);
        var graphicsRead = new VersionedRenderGraph.Pass("test:graphics_sample", List.of(
                new VersionedRenderGraph.InputSlot("input",
                        new VersionedRenderGraph.ResourceVersion("test:compute_output", 1),
                        VersionedRenderGraph.SlotType.anyColor())), List.of());
        var compiled = VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(storage), List.of(graphicsRead, computeWrite)));

        var barrier = TextureBarrierPlanner.plan(compiled)
                .beforePass("test:graphics_sample").getFirst();

        assertEquals("test:compute_write", barrier.producerPass());
        assertEquals(TextureBarrierPlanner.Layout.GENERAL, barrier.oldLayout());
        assertEquals(TextureBarrierPlanner.Layout.SHADER_READ_ONLY_OPTIMAL, barrier.newLayout());
        assertEquals(TextureBarrierPlanner.Access.SHADER_WRITE.bit(), barrier.sourceAccess());
        assertEquals(TextureBarrierPlanner.Access.SHADER_READ.bit(), barrier.destinationAccess());
        assertEquals(List.of(TextureBarrierPlanner.PipelineStage.COMPUTE_SHADER), barrier.sourceStages());
        assertEquals(List.of(TextureBarrierPlanner.PipelineStage.VERTEX_SHADER,
                TextureBarrierPlanner.PipelineStage.FRAGMENT_SHADER), barrier.destinationStages());
    }

    @Test
    void transitionsNewStorageImageFromUndefinedToGeneralBeforeFirstComputeWrite() {
        var storage = new RenderResourceDescriptor("test:new_storage", RenderResourceDescriptor.Format.RGBA16F,
                32, 32, 1, Set.of(RenderResourceDescriptor.Usage.STORAGE),
                RenderResourceDescriptor.Ownership.PERSISTENT);
        var write = new VersionedRenderGraph.Pass("test:first_compute_write", List.of(), List.of(
                new VersionedRenderGraph.OutputSlot("output",
                        new VersionedRenderGraph.ResourceVersion("test:new_storage", 1),
                        VersionedRenderGraph.SlotType.anyColor(),
                        VersionedRenderGraph.AttachmentOps.storageWrite())),
                VersionedRenderGraph.PassKind.COMPUTE);
        var compiled = VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(storage), List.of(write)));

        var barrier = TextureBarrierPlanner.plan(compiled)
                .beforePass("test:first_compute_write").getFirst();

        assertEquals("shandy:initial", barrier.producerPass());
        assertEquals(TextureBarrierPlanner.Layout.UNDEFINED, barrier.oldLayout());
        assertEquals(TextureBarrierPlanner.Layout.GENERAL, barrier.newLayout());
        assertEquals(0, barrier.sourceAccess());
        assertEquals(TextureBarrierPlanner.Access.SHADER_WRITE.bit(), barrier.destinationAccess());
        assertEquals(List.of(TextureBarrierPlanner.PipelineStage.TOP_OF_PIPE), barrier.sourceStages());
        assertEquals(List.of(TextureBarrierPlanner.PipelineStage.COMPUTE_SHADER), barrier.destinationStages());
    }

    @Test
    void leavesExternallySeededVersionZeroStateToImporter() {
        var imported = new RenderResourceDescriptor("test:external", RenderResourceDescriptor.Format.RGBA8,
                32, 32, 1, Set.of(RenderResourceDescriptor.Usage.SAMPLED),
                RenderResourceDescriptor.Ownership.IMPORTED);
        var read = new VersionedRenderGraph.Pass("test:read", List.of(
                new VersionedRenderGraph.InputSlot("input",
                        new VersionedRenderGraph.ResourceVersion("test:external", 0),
                        VersionedRenderGraph.SlotType.anyColor())), List.of());
        var compiled = VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(imported), List.of(read)));
        assertTrue(TextureBarrierPlanner.plan(compiled).barriers().isEmpty());
    }

    @Test
    void rejectsConsumptionOfDiscardedAttachmentVersion() {
        var color = new RenderResourceDescriptor("test:discarded", RenderResourceDescriptor.Format.RGBA8,
                16, 16, 1,
                Set.of(RenderResourceDescriptor.Usage.COLOR_ATTACHMENT, RenderResourceDescriptor.Usage.SAMPLED),
                RenderResourceDescriptor.Ownership.PERSISTENT);
        var write = new VersionedRenderGraph.Pass("test:write", List.of(), List.of(
                new VersionedRenderGraph.OutputSlot("output",
                        new VersionedRenderGraph.ResourceVersion("test:discarded", 1),
                        VersionedRenderGraph.SlotType.anyColor(),
                        new VersionedRenderGraph.AttachmentOps(VersionedRenderGraph.AttachmentLoadOp.CLEAR,
                                VersionedRenderGraph.AttachmentStoreOp.DISCARD))));
        var read = new VersionedRenderGraph.Pass("test:read", List.of(
                new VersionedRenderGraph.InputSlot("input",
                        new VersionedRenderGraph.ResourceVersion("test:discarded", 1),
                        VersionedRenderGraph.SlotType.anyColor())), List.of());
        assertThrows(IllegalArgumentException.class, () -> VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(color), List.of(read, write))),
                "The compiler must reject reads from a version whose producer discards its contents");
    }
}
