package dev.chunkover.shandy.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class VersionedRenderGraphCompilerTest {
    private static final VersionedRenderGraph.SlotType COLOR =
            VersionedRenderGraph.SlotType.anyColor();

    private static RenderResourceDescriptor resource(String id,
            RenderResourceDescriptor.Format format,
            RenderResourceDescriptor.Ownership ownership) {
        Set<RenderResourceDescriptor.Usage> usages = format == RenderResourceDescriptor.Format.DEPTH32F
                ? Set.of(RenderResourceDescriptor.Usage.SAMPLED,
                        RenderResourceDescriptor.Usage.DEPTH_ATTACHMENT)
                : Set.of(RenderResourceDescriptor.Usage.SAMPLED,
                        RenderResourceDescriptor.Usage.COLOR_ATTACHMENT);
        return new RenderResourceDescriptor(id, format, 1280, 720, 1, usages, ownership);
    }

    @Test
    void compilesVersionedPassesInDependencyOrder() {
        var scene = resource("test:scene", RenderResourceDescriptor.Format.RGBA8,
                RenderResourceDescriptor.Ownership.IMPORTED);
        var work = resource("test:work", RenderResourceDescriptor.Format.RGBA16F,
                RenderResourceDescriptor.Ownership.TRANSIENT);
        var output = resource("test:output", RenderResourceDescriptor.Format.RGBA8,
                RenderResourceDescriptor.Ownership.EXPORTED);

        var first = new VersionedRenderGraph.Pass("test:first",
                List.of(new VersionedRenderGraph.InputSlot("source",
                                new VersionedRenderGraph.ResourceVersion("test:scene", 0), COLOR)),
                List.of(new VersionedRenderGraph.OutputSlot("target",
                                new VersionedRenderGraph.ResourceVersion("test:work", 1), COLOR)));
        var second = new VersionedRenderGraph.Pass("test:second",
                List.of(new VersionedRenderGraph.InputSlot("source",
                                new VersionedRenderGraph.ResourceVersion("test:work", 1), COLOR)),
                List.of(new VersionedRenderGraph.OutputSlot("target",
                                new VersionedRenderGraph.ResourceVersion("test:output", 1), COLOR)));

        var compiled = VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(output, work, scene), List.of(second, first)));
        assertEquals(List.of("test:first", "test:second"),
                compiled.orderedPasses().stream().map(VersionedRenderGraph.Pass::id).toList());
    }

    @Test
    void rejectsIncompatibleSlotFormat() {
        var depth = resource("test:depth", RenderResourceDescriptor.Format.DEPTH32F,
                RenderResourceDescriptor.Ownership.IMPORTED);
        var pass = new VersionedRenderGraph.Pass("test:sample",
                List.of(new VersionedRenderGraph.InputSlot("color",
                        new VersionedRenderGraph.ResourceVersion("test:depth", 0), COLOR)),
                List.of());
        assertThrows(IllegalArgumentException.class, () -> VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(depth), List.of(pass))));
    }

    @Test
    void rejectsWrongDimensionsAndSampleCount() {
        var scene = resource("test:scene", RenderResourceDescriptor.Format.RGBA8,
                RenderResourceDescriptor.Ownership.IMPORTED);
        var strict = new VersionedRenderGraph.SlotType(
                Set.of(RenderResourceDescriptor.Format.RGBA8), 640, 360, 4);
        var pass = new VersionedRenderGraph.Pass("test:sample",
                List.of(new VersionedRenderGraph.InputSlot("source",
                        new VersionedRenderGraph.ResourceVersion("test:scene", 0), strict)),
                List.of());
        assertThrows(IllegalArgumentException.class, () -> VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(scene), List.of(pass))));
    }

    @Test
    void requiresPreviousVersionWhenUpdatingResource() {
        var history = resource("test:history", RenderResourceDescriptor.Format.RGBA8,
                RenderResourceDescriptor.Ownership.HISTORY);
        var pass = new VersionedRenderGraph.Pass("test:update",
                List.of(),
                List.of(new VersionedRenderGraph.OutputSlot("next",
                        new VersionedRenderGraph.ResourceVersion("test:history", 2), COLOR,
                        new VersionedRenderGraph.AttachmentOps(
                                VersionedRenderGraph.AttachmentLoadOp.LOAD,
                                VersionedRenderGraph.AttachmentStoreOp.STORE))));
        assertThrows(IllegalArgumentException.class, () -> VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(history), List.of(pass))));
    }

    @Test
    void acceptsExplicitClearForAResourceVersionWithoutReadingItsPreviousValue() {
        var target = resource("test:target", RenderResourceDescriptor.Format.RGBA8,
                RenderResourceDescriptor.Ownership.TRANSIENT);
        var pass = new VersionedRenderGraph.Pass("test:clear",
                List.of(),
                List.of(new VersionedRenderGraph.OutputSlot("target",
                        new VersionedRenderGraph.ResourceVersion("test:target", 1), COLOR,
                        new VersionedRenderGraph.AttachmentOps(
                                VersionedRenderGraph.AttachmentLoadOp.CLEAR,
                                VersionedRenderGraph.AttachmentStoreOp.STORE))));
        var compiled = VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(target), List.of(pass)));
        assertEquals(List.of("test:clear"),
                compiled.orderedPasses().stream().map(VersionedRenderGraph.Pass::id).toList());
    }

    @Test
    void acceptsLoadWhenPreviousVersionIsAnInput() {
        var history = resource("test:history", RenderResourceDescriptor.Format.RGBA8,
                RenderResourceDescriptor.Ownership.HISTORY);
        var seed = new VersionedRenderGraph.Pass("test:seed",
                List.of(new VersionedRenderGraph.InputSlot("previous",
                        new VersionedRenderGraph.ResourceVersion("test:history", 0), COLOR)),
                List.of(new VersionedRenderGraph.OutputSlot("current",
                        new VersionedRenderGraph.ResourceVersion("test:history", 1), COLOR)));
        var update = new VersionedRenderGraph.Pass("test:update",
                List.of(new VersionedRenderGraph.InputSlot("previous",
                        new VersionedRenderGraph.ResourceVersion("test:history", 1), COLOR,
                        VersionedRenderGraph.InputAccess.ATTACHMENT_LOAD)),
                List.of(new VersionedRenderGraph.OutputSlot("next",
                        new VersionedRenderGraph.ResourceVersion("test:history", 2), COLOR,
                        new VersionedRenderGraph.AttachmentOps(
                                VersionedRenderGraph.AttachmentLoadOp.LOAD,
                                VersionedRenderGraph.AttachmentStoreOp.STORE))));
        var compiled = VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(history), List.of(update, seed)));
        assertEquals(List.of("test:seed", "test:update"),
                compiled.orderedPasses().stream().map(VersionedRenderGraph.Pass::id).toList());
    }

    @Test
    void rejectsDiscardedAttachmentWhenAnotherPassConsumesItsVersion() {
        var target = resource("test:target", RenderResourceDescriptor.Format.RGBA8,
                RenderResourceDescriptor.Ownership.TRANSIENT);
        var first = new VersionedRenderGraph.Pass("test:produce",
                List.of(),
                List.of(new VersionedRenderGraph.OutputSlot("target",
                        new VersionedRenderGraph.ResourceVersion("test:target", 1), COLOR,
                        new VersionedRenderGraph.AttachmentOps(
                                VersionedRenderGraph.AttachmentLoadOp.CLEAR,
                                VersionedRenderGraph.AttachmentStoreOp.DISCARD))));
        var second = new VersionedRenderGraph.Pass("test:consume",
                List.of(new VersionedRenderGraph.InputSlot("source",
                        new VersionedRenderGraph.ResourceVersion("test:target", 1), COLOR)),
                List.of());
        assertThrows(IllegalArgumentException.class, () -> VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(target), List.of(first, second))));
    }

    @Test
    void compilesColorAndDepthAttachmentsInOnePass() {
        var source = resource("test:source", RenderResourceDescriptor.Format.RGBA8,
                RenderResourceDescriptor.Ownership.IMPORTED);
        var color = resource("test:color", RenderResourceDescriptor.Format.RGBA8,
                RenderResourceDescriptor.Ownership.TRANSIENT);
        var depth = resource("test:depth", RenderResourceDescriptor.Format.DEPTH32F,
                RenderResourceDescriptor.Ownership.TRANSIENT);
        var depthType = new VersionedRenderGraph.SlotType(
                Set.of(RenderResourceDescriptor.Format.DEPTH32F), 1280, 720, 1);
        var pass = new VersionedRenderGraph.Pass("test:color_depth",
                List.of(new VersionedRenderGraph.InputSlot("source",
                        new VersionedRenderGraph.ResourceVersion("test:source", 0), COLOR)),
                List.of(
                        new VersionedRenderGraph.OutputSlot("color",
                                new VersionedRenderGraph.ResourceVersion("test:color", 1), COLOR),
                        new VersionedRenderGraph.OutputSlot("depth",
                                new VersionedRenderGraph.ResourceVersion("test:depth", 1), depthType)));
        var compiled = VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(source, color, depth), List.of(pass)));
        assertEquals(List.of("test:color_depth"),
                compiled.orderedPasses().stream().map(VersionedRenderGraph.Pass::id).toList());
    }

    @Test
    void compilesDepthLoadWhenPreviousDepthVersionIsAnInput() {
        var depth = new RenderResourceDescriptor("test:depth",
                RenderResourceDescriptor.Format.DEPTH32F, 1280, 720, 1,
                Set.of(RenderResourceDescriptor.Usage.DEPTH_ATTACHMENT),
                RenderResourceDescriptor.Ownership.TRANSIENT);
        var depthType = new VersionedRenderGraph.SlotType(
                Set.of(RenderResourceDescriptor.Format.DEPTH32F), 1280, 720, 1);
        var pass = new VersionedRenderGraph.Pass("test:depth_load",
                List.of(new VersionedRenderGraph.InputSlot("previous",
                        new VersionedRenderGraph.ResourceVersion("test:depth", 1), depthType,
                        VersionedRenderGraph.InputAccess.ATTACHMENT_LOAD)),
                List.of(new VersionedRenderGraph.OutputSlot("next",
                        new VersionedRenderGraph.ResourceVersion("test:depth", 2), depthType,
                        new VersionedRenderGraph.AttachmentOps(
                                VersionedRenderGraph.AttachmentLoadOp.LOAD,
                                VersionedRenderGraph.AttachmentStoreOp.STORE))));
        var seed = new VersionedRenderGraph.Pass("test:seed",
                List.of(),
                List.of(new VersionedRenderGraph.OutputSlot("first",
                        new VersionedRenderGraph.ResourceVersion("test:depth", 1), depthType)));
        var compiled = VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(depth), List.of(pass, seed)));
        assertEquals(List.of("test:seed", "test:depth_load"),
                compiled.orderedPasses().stream().map(VersionedRenderGraph.Pass::id).toList());
    }

    @Test
    void acceptsAttachmentLoadFromExternallySeededHistoryVersionZero() {
        var historyDepth = new RenderResourceDescriptor("test:history_depth",
                RenderResourceDescriptor.Format.DEPTH32F, 1280, 720, 1,
                Set.of(RenderResourceDescriptor.Usage.DEPTH_ATTACHMENT),
                RenderResourceDescriptor.Ownership.HISTORY);
        var depthType = new VersionedRenderGraph.SlotType(
                Set.of(RenderResourceDescriptor.Format.DEPTH32F), 1280, 720, 1);
        var pass = new VersionedRenderGraph.Pass("test:history_load",
                List.of(new VersionedRenderGraph.InputSlot("previous",
                        new VersionedRenderGraph.ResourceVersion("test:history_depth", 0), depthType,
                        VersionedRenderGraph.InputAccess.ATTACHMENT_LOAD)),
                List.of(new VersionedRenderGraph.OutputSlot("next",
                        new VersionedRenderGraph.ResourceVersion("test:history_depth", 1), depthType,
                        new VersionedRenderGraph.AttachmentOps(
                                VersionedRenderGraph.AttachmentLoadOp.LOAD,
                                VersionedRenderGraph.AttachmentStoreOp.STORE))));
        var compiled = VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(historyDepth), List.of(pass)));
        assertEquals(List.of("test:history_load"),
                compiled.orderedPasses().stream().map(VersionedRenderGraph.Pass::id).toList());
    }

    @Test
    void rejectsUnpairedAttachmentLoadInput() {
        var depth = new RenderResourceDescriptor("test:depth",
                RenderResourceDescriptor.Format.DEPTH32F, 1280, 720, 1,
                Set.of(RenderResourceDescriptor.Usage.DEPTH_ATTACHMENT),
                RenderResourceDescriptor.Ownership.HISTORY);
        var depthType = new VersionedRenderGraph.SlotType(
                Set.of(RenderResourceDescriptor.Format.DEPTH32F), 1280, 720, 1);
        var pass = new VersionedRenderGraph.Pass("test:orphan_load",
                List.of(new VersionedRenderGraph.InputSlot("previous_depth",
                        new VersionedRenderGraph.ResourceVersion("test:depth", 1), depthType,
                        VersionedRenderGraph.InputAccess.ATTACHMENT_LOAD)),
                List.of());
        assertThrows(IllegalArgumentException.class, () -> VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(depth), List.of(pass))));
    }

    @Test
    void attachmentClearValuesAreConfigurableAndValidated() {
        var color = VersionedRenderGraph.AttachmentClearValue.color(0.1f, 0.2f, 0.3f, 0.4f);
        assertEquals(0.1f, color.red());
        assertEquals(0.4f, color.alpha());
        var depth = VersionedRenderGraph.AttachmentClearValue.depth(0.25f);
        assertEquals(0.25f, depth.depth());
        assertThrows(IllegalArgumentException.class,
                () -> VersionedRenderGraph.AttachmentClearValue.depth(1.5f));
        assertThrows(IllegalArgumentException.class,
                () -> new VersionedRenderGraph.AttachmentClearValue(0, 0, 0, 0, 1, 256));
    }

    @Test
    void rejectsImportedResourceWrites() {
        var scene = resource("test:scene", RenderResourceDescriptor.Format.RGBA8,
                RenderResourceDescriptor.Ownership.IMPORTED);
        var pass = new VersionedRenderGraph.Pass("test:overwrite",
                List.of(),
                List.of(new VersionedRenderGraph.OutputSlot("target",
                        new VersionedRenderGraph.ResourceVersion("test:scene", 1), COLOR)));
        assertThrows(IllegalArgumentException.class, () -> VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(scene), List.of(pass))));
    }
    @Test
    void rejectsReadingAndWritingTheSameResourceVersionInOnePass() {
        var work = resource("test:work", RenderResourceDescriptor.Format.RGBA8,
                RenderResourceDescriptor.Ownership.TRANSIENT);
        assertThrows(IllegalArgumentException.class, () -> new VersionedRenderGraph.Pass(
                "test:feedback",
                List.of(new VersionedRenderGraph.InputSlot("source",
                        new VersionedRenderGraph.ResourceVersion("test:work", 1), COLOR)),
                List.of(new VersionedRenderGraph.OutputSlot("target",
                        new VersionedRenderGraph.ResourceVersion("test:work", 1), COLOR))));
    }

    @Test
    void compilesComputeStorageWriteThenReadDependency() {
        var storage = new RenderResourceDescriptor("test:storage",
                RenderResourceDescriptor.Format.RGBA16F, 1280, 720, 1,
                Set.of(RenderResourceDescriptor.Usage.STORAGE),
                RenderResourceDescriptor.Ownership.TRANSIENT);
        var type = new VersionedRenderGraph.SlotType(
                Set.of(RenderResourceDescriptor.Format.RGBA16F), 1280, 720, 1);
        var produce = new VersionedRenderGraph.Pass("test:compute_produce", List.of(),
                List.of(new VersionedRenderGraph.OutputSlot("storage",
                        new VersionedRenderGraph.ResourceVersion("test:storage", 1), type,
                        VersionedRenderGraph.AttachmentOps.storageWrite())),
                VersionedRenderGraph.PassKind.COMPUTE);
        var consume = new VersionedRenderGraph.Pass("test:compute_consume",
                List.of(new VersionedRenderGraph.InputSlot("storage",
                        new VersionedRenderGraph.ResourceVersion("test:storage", 1), type,
                        VersionedRenderGraph.InputAccess.STORAGE_READ)),
                List.of(), VersionedRenderGraph.PassKind.COMPUTE);
        var compiled = VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(storage), List.of(consume, produce)));
        assertEquals(List.of("test:compute_produce", "test:compute_consume"),
                compiled.orderedPasses().stream().map(VersionedRenderGraph.Pass::id).toList());
        assertEquals(VersionedRenderGraph.PassKind.COMPUTE, compiled.orderedPasses().get(0).kind());
    }

    @Test
    void rejectsComputePassUsingAttachmentLoadInput() {
        var history = new RenderResourceDescriptor("test:history",
                RenderResourceDescriptor.Format.RGBA16F, 1280, 720, 1,
                Set.of(RenderResourceDescriptor.Usage.COLOR_ATTACHMENT),
                RenderResourceDescriptor.Ownership.HISTORY);
        var type = new VersionedRenderGraph.SlotType(
                Set.of(RenderResourceDescriptor.Format.RGBA16F), 1280, 720, 1);
        var compute = new VersionedRenderGraph.Pass("test:compute",
                List.of(new VersionedRenderGraph.InputSlot("previous",
                        new VersionedRenderGraph.ResourceVersion("test:history", 0), type,
                        VersionedRenderGraph.InputAccess.ATTACHMENT_LOAD)),
                List.of(), VersionedRenderGraph.PassKind.COMPUTE);
        assertThrows(IllegalArgumentException.class, () -> VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(history), List.of(compute))));
    }

    @Test
    void rejectsComputeOutputWithoutStorageUsage() {
        var target = new RenderResourceDescriptor("test:target",
                RenderResourceDescriptor.Format.RGBA16F, 1280, 720, 1,
                Set.of(RenderResourceDescriptor.Usage.COLOR_ATTACHMENT),
                RenderResourceDescriptor.Ownership.TRANSIENT);
        var type = new VersionedRenderGraph.SlotType(
                Set.of(RenderResourceDescriptor.Format.RGBA16F), 1280, 720, 1);
        var compute = new VersionedRenderGraph.Pass("test:compute", List.of(),
                List.of(new VersionedRenderGraph.OutputSlot("target",
                        new VersionedRenderGraph.ResourceVersion("test:target", 1), type,
                        VersionedRenderGraph.AttachmentOps.storageWrite())),
                VersionedRenderGraph.PassKind.COMPUTE);
        assertThrows(IllegalArgumentException.class, () -> VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(target), List.of(compute))));
    }

    @Test
    void rejectsStorageReadInGraphicsPass() {
        var storage = new RenderResourceDescriptor("test:storage",
                RenderResourceDescriptor.Format.RGBA16F, 1280, 720, 1,
                Set.of(RenderResourceDescriptor.Usage.STORAGE),
                RenderResourceDescriptor.Ownership.HISTORY);
        var type = new VersionedRenderGraph.SlotType(
                Set.of(RenderResourceDescriptor.Format.RGBA16F), 1280, 720, 1);
        var graphics = new VersionedRenderGraph.Pass("test:graphics",
                List.of(new VersionedRenderGraph.InputSlot("storage",
                        new VersionedRenderGraph.ResourceVersion("test:storage", 0), type,
                        VersionedRenderGraph.InputAccess.STORAGE_READ)),
                List.of());
        assertThrows(IllegalArgumentException.class, () -> VersionedRenderGraphCompiler.compile(
                new VersionedRenderGraph(List.of(storage), List.of(graphics))));
    }

}
