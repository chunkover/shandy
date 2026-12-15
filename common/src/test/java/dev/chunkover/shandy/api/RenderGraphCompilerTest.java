package dev.chunkover.shandy.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RenderGraphCompilerTest {
    private static RenderResourceDescriptor resource(String id,
            RenderResourceDescriptor.Ownership ownership) {
        return new RenderResourceDescriptor(id, RenderResourceDescriptor.Format.RGBA8,
                1920, 1080, 1,
                Set.of(RenderResourceDescriptor.Usage.SAMPLED,
                        RenderResourceDescriptor.Usage.COLOR_ATTACHMENT),
                ownership);
    }

    @Test
    void producesStableDependencyOrderIndependentOfDeclarationOrder() {
        var scene = resource("test:scene", RenderResourceDescriptor.Ownership.IMPORTED);
        var intermediate = resource("test:intermediate", RenderResourceDescriptor.Ownership.TRANSIENT);
        var output = resource("test:output", RenderResourceDescriptor.Ownership.EXPORTED);
        var first = new RenderGraph.Pass("test:first", List.of("test:scene"), List.of("test:intermediate"));
        var second = new RenderGraph.Pass("test:second", List.of("test:intermediate"), List.of("test:output"));

        var graph = new RenderGraph(List.of(output, intermediate, scene), List.of(second, first));
        var compiled = RenderGraphCompiler.compile(graph);

        assertEquals(List.of("test:first", "test:second"),
                compiled.orderedPasses().stream().map(RenderGraph.Pass::id).toList());
    }

    @Test
    void rejectsUnknownResources() {
        var pass = new RenderGraph.Pass("test:pass", List.of("test:missing"), List.of());
        assertThrows(IllegalArgumentException.class,
                () -> RenderGraphCompiler.compile(new RenderGraph(List.of(), List.of(pass))));
    }

    @Test
    void rejectsTransientResourceReadBeforeProduction() {
        var transientResource = resource("test:temporary", RenderResourceDescriptor.Ownership.TRANSIENT);
        var pass = new RenderGraph.Pass("test:consumer", List.of("test:temporary"), List.of());
        assertThrows(IllegalArgumentException.class,
                () -> RenderGraphCompiler.compile(new RenderGraph(List.of(transientResource), List.of(pass))));
    }

    @Test
    void rejectsMultipleWriters() {
        var target = resource("test:target", RenderResourceDescriptor.Ownership.TRANSIENT);
        var a = new RenderGraph.Pass("test:a", List.of(), List.of("test:target"));
        var b = new RenderGraph.Pass("test:b", List.of(), List.of("test:target"));
        assertThrows(IllegalArgumentException.class,
                () -> RenderGraphCompiler.compile(new RenderGraph(List.of(target), List.of(a, b))));
    }

    @Test
    void rejectsWritesWithoutAttachmentUsage() {
        var sampled = new RenderResourceDescriptor("test:sampled", RenderResourceDescriptor.Format.RGBA8,
                64, 64, 1, Set.of(RenderResourceDescriptor.Usage.SAMPLED),
                RenderResourceDescriptor.Ownership.TRANSIENT);
        var pass = new RenderGraph.Pass("test:writer", List.of(), List.of("test:sampled"));
        assertThrows(IllegalArgumentException.class,
                () -> RenderGraphCompiler.compile(new RenderGraph(List.of(sampled), List.of(pass))));
    }
}
