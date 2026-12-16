package dev.chunkover.shandy.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.chunkover.shandy.api.RenderResourceDescriptor;
import dev.chunkover.shandy.api.VersionedRenderGraph;
import java.util.List;
import java.util.Set;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;

class RenderGraphRuntimeTest {
    private static VersionedRenderGraph graph() {
        var color = new RenderResourceDescriptor("test:source", RenderResourceDescriptor.Format.RGBA8,
                32, 32, 1, Set.of(RenderResourceDescriptor.Usage.SAMPLED,
                RenderResourceDescriptor.Usage.COLOR_ATTACHMENT), RenderResourceDescriptor.Ownership.IMPORTED);
        var transientColor = new RenderResourceDescriptor("test:temporary", RenderResourceDescriptor.Format.RGBA8,
                32, 32, 1, Set.of(RenderResourceDescriptor.Usage.SAMPLED,
                RenderResourceDescriptor.Usage.COLOR_ATTACHMENT), RenderResourceDescriptor.Ownership.TRANSIENT);
        var exported = new RenderResourceDescriptor("test:output", RenderResourceDescriptor.Format.RGBA8,
                32, 32, 1, Set.of(RenderResourceDescriptor.Usage.SAMPLED,
                RenderResourceDescriptor.Usage.COLOR_ATTACHMENT), RenderResourceDescriptor.Ownership.EXPORTED);
        var type = VersionedRenderGraph.SlotType.anyColor();
        return new VersionedRenderGraph(List.of(color, transientColor, exported), List.of(
                new VersionedRenderGraph.Pass("test:first",
                        List.of(new VersionedRenderGraph.InputSlot("source",
                                new VersionedRenderGraph.ResourceVersion("test:source", 0), type)),
                        List.of(new VersionedRenderGraph.OutputSlot("target",
                                new VersionedRenderGraph.ResourceVersion("test:temporary", 1), type))),
                new VersionedRenderGraph.Pass("test:second",
                        List.of(new VersionedRenderGraph.InputSlot("source",
                                new VersionedRenderGraph.ResourceVersion("test:temporary", 1), type)),
                        List.of(new VersionedRenderGraph.OutputSlot("target",
                                new VersionedRenderGraph.ResourceVersion("test:output", 1), type)))));
    }

    @Test void orchestratesPrepareAllocateExecuteAndScopedRelease() {
        var prepared = RenderGraphRuntime.prepare(graph());
        assertEquals(2, prepared.compiled().orderedPasses().size());
        var registry = new ResourceRegistry<String>();
        var destroyed = new ArrayList<String>();
        var allocated = prepared.allocate(registry, new TransientResourceAllocator.ResourceFactory<>() {
            @Override public String create(RenderResourceDescriptor descriptor) { return "gpu:" + descriptor.id(); }
            @Override public void destroy(String resource) { destroyed.add(resource); }
        });
        assertEquals(1, allocated.physicalAllocationCount());

        var scope = allocated.executeScoped((version, descriptor) ->
                new ResourceLease<>("external:" + version.resourceId(), () -> {}), context -> {
                    context.input("source").value();
                    context.output("target").value();
                });
        assertEquals(2, scope.result().executedPasses());
        allocated.close();
        assertEquals(List.of(), destroyed);
        scope.close();
        assertEquals(List.of("gpu:test:temporary"), destroyed);
        assertThrows(IllegalStateException.class, () -> allocated.executeScoped(
                (version, descriptor) -> new ResourceLease<>("unused", () -> {}), context -> {}));
        registry.close();
    }

    @Test void failedRecordingReleasesLeasesAndTransientAllocations() {
        var registry = new ResourceRegistry<String>();
        var destroyed = new ArrayList<String>();
        var allocated = RenderGraphRuntime.prepare(graph()).allocate(registry,
                new TransientResourceAllocator.ResourceFactory<>() {
                    @Override public String create(RenderResourceDescriptor descriptor) { return "temporary"; }
                    @Override public void destroy(String resource) { destroyed.add(resource); }
                });
        assertThrows(IllegalStateException.class, () -> allocated.executeScoped(
                (version, descriptor) -> new ResourceLease<>("external", () -> {}),
                context -> { throw new IllegalStateException("record failed"); }));
        allocated.close();
        assertEquals(List.of("temporary"), destroyed);
        registry.close();
    }

    @Test void rejectsNullGraphBeforeAllocatingResources() {
        assertThrows(NullPointerException.class, () -> RenderGraphRuntime.prepare(null));
    }
    @Test void derivesComputeBackendRequirementsBeforeAllocation() {
        var storage = new RenderResourceDescriptor("test:storage", RenderResourceDescriptor.Format.RGBA16F,
                16, 16, 1, Set.of(RenderResourceDescriptor.Usage.STORAGE),
                RenderResourceDescriptor.Ownership.TRANSIENT);
        var type = new VersionedRenderGraph.SlotType(
                Set.of(RenderResourceDescriptor.Format.RGBA16F), 16, 16, 1);
        var compute = new VersionedRenderGraph.Pass("test:compute", List.of(),
                List.of(new VersionedRenderGraph.OutputSlot("storage",
                        new VersionedRenderGraph.ResourceVersion("test:storage", 1), type,
                        VersionedRenderGraph.AttachmentOps.storageWrite())),
                VersionedRenderGraph.PassKind.COMPUTE);
        var prepared = RenderGraphRuntime.prepare(new VersionedRenderGraph(List.of(storage), List.of(compute)));
        assertEquals(Set.of(RenderCapability.COMPUTE_PASSES, RenderCapability.STORAGE_RESOURCES),
                prepared.requiredCapabilities());
    }

    @Test void graphicsGraphsDoNotRequireComputeCapabilities() {
        assertEquals(Set.of(), RenderGraphRuntime.prepare(graph()).requiredCapabilities());
    }

}
