package dev.chunkover.shandy.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.chunkover.shandy.api.RenderResourceDescriptor;
import dev.chunkover.shandy.api.TransientResourcePlanner;
import dev.chunkover.shandy.api.VersionedRenderGraph;
import dev.chunkover.shandy.api.VersionedRenderGraphCompiler;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RenderGraphExecutorTest {
    private static final VersionedRenderGraph.SlotType COLOR =
            VersionedRenderGraph.SlotType.anyColor();

    private static RenderResourceDescriptor resource(String id,
            RenderResourceDescriptor.Ownership ownership) {
        return new RenderResourceDescriptor(id, RenderResourceDescriptor.Format.RGBA8,
                64, 64, 1,
                Set.of(RenderResourceDescriptor.Usage.SAMPLED,
                        RenderResourceDescriptor.Usage.COLOR_ATTACHMENT), ownership);
    }

    private static VersionedRenderGraph graph() {
        return new VersionedRenderGraph(List.of(
                resource("test:scene", RenderResourceDescriptor.Ownership.IMPORTED),
                resource("test:intermediate", RenderResourceDescriptor.Ownership.TRANSIENT),
                resource("test:result", RenderResourceDescriptor.Ownership.EXPORTED)), List.of(
                new VersionedRenderGraph.Pass("test:produce", List.of(
                        new VersionedRenderGraph.InputSlot("source",
                                new VersionedRenderGraph.ResourceVersion("test:scene", 0), COLOR)),
                        List.of(new VersionedRenderGraph.OutputSlot("target",
                                new VersionedRenderGraph.ResourceVersion("test:intermediate", 1), COLOR))),
                new VersionedRenderGraph.Pass("test:composite", List.of(
                        new VersionedRenderGraph.InputSlot("source",
                                new VersionedRenderGraph.ResourceVersion("test:intermediate", 1), COLOR)),
                        List.of(new VersionedRenderGraph.OutputSlot("target",
                                new VersionedRenderGraph.ResourceVersion("test:result", 1), COLOR)))));
    }

    @Test
    void resolvesSlotsInCompiledOrderAndClosesEveryPassLease() {
        var compiled = VersionedRenderGraphCompiler.compile(graph());
        var plan = TransientResourcePlanner.plan(compiled);
        var registry = new ResourceRegistry<String>();
        var scene = registry.register("test:scene", ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT, "scene-texture", () -> {});
        var result = registry.register("test:result", ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT, "result-texture", () -> {});
        var allocations = TransientResourceAllocator.allocate(plan, registry,
                new TransientResourceAllocator.ResourceFactory<>() {
                    @Override public String create(RenderResourceDescriptor descriptor) {
                        return "transient:" + descriptor.id();
                    }
                    @Override public void destroy(String value) {}
                });
        var observed = new ArrayList<String>();
        var retained = new ArrayList<RenderGraphExecutor.BoundResource<String>>();

        var execution = RenderGraphExecutor.execute(compiled, allocations,
                (version, descriptor) -> registry.acquire(
                        version.resourceId().equals("test:scene") ? scene : result),
                context -> {
                    observed.add(context.pass().id() + ":" + context.input("source").value()
                            + "->" + context.output("target").value());
                    retained.add(context.input("source"));
                });

        assertEquals(2, execution.executedPasses());
        assertEquals(List.of(
                "test:produce:scene-texture->transient:test:intermediate",
                "test:composite:transient:test:intermediate->result-texture"), observed);
        assertThrows(IllegalStateException.class, () -> retained.getFirst().value());

        allocations.close();
        registry.close();
    }

    @Test
    void scopedExecutionRetainsResourcesUntilCommandRecordingScopeCloses() {
        var compiled = VersionedRenderGraphCompiler.compile(graph());
        var registry = new ResourceRegistry<String>();
        var destroyed = new ArrayList<String>();
        var scene = registry.register("test:scene", ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT, "scene", () -> destroyed.add("scene"));
        var result = registry.register("test:result", ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT, "result", () -> destroyed.add("result"));
        var allocations = TransientResourceAllocator.allocate(
                TransientResourcePlanner.plan(compiled), registry,
                new TransientResourceAllocator.ResourceFactory<>() {
                    @Override public String create(RenderResourceDescriptor descriptor) {
                        return "transient:" + descriptor.id();
                    }
                    @Override public void destroy(String value) {
                        destroyed.add(value);
                    }
                });

        var retained = new ArrayList<RenderGraphExecutor.BoundResource<String>>();
        var scope = RenderGraphExecutor.executeScoped(compiled, allocations,
                (version, descriptor) -> registry.acquire(
                        version.resourceId().equals("test:scene") ? scene : result),
                context -> {
                    retained.addAll(context.inputs().values());
                    retained.addAll(context.outputs().values());
                });

        assertEquals(2, scope.result().executedPasses());
        assertEquals("scene", retained.getFirst().value());
        registry.unregister(scene);
        registry.unregister(result);
        allocations.close();
        assertEquals(List.of(), destroyed);
        assertEquals("transient:test:intermediate", retained.get(1).value());

        scope.close();
        assertEquals(3, destroyed.size());
        assertThrows(IllegalStateException.class, () -> retained.getFirst().value());
        registry.close();
    }

    @Test
    void closesAlreadyAcquiredPassLeasesWhenPassCallbackFails() {
        var compiled = VersionedRenderGraphCompiler.compile(graph());
        var plan = TransientResourcePlanner.plan(compiled);
        var registry = new ResourceRegistry<String>();
        var sceneDestroyed = new ArrayList<String>();
        var scene = registry.register("test:scene", ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT, "scene", () -> sceneDestroyed.add("scene"));
        var result = registry.register("test:result", ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT, "result", () -> {});
        var allocations = TransientResourceAllocator.allocate(plan, registry,
                new TransientResourceAllocator.ResourceFactory<>() {
                    @Override public String create(RenderResourceDescriptor descriptor) {
                        return "transient";
                    }
                    @Override public void destroy(String value) {}
                });

        assertThrows(IllegalStateException.class, () -> RenderGraphExecutor.execute(
                compiled, allocations,
                (version, descriptor) -> registry.acquire(
                        version.resourceId().equals("test:scene") ? scene : result),
                context -> { throw new IllegalStateException("pass failed"); }));

        registry.unregister(scene);
        assertEquals(List.of("scene"), sceneDestroyed);
        allocations.close();
        registry.close();
    }

    @Test
    void attemptsEveryLeaseReleaseWhenOneReleaserThrowsAnError() {
        var compiled = VersionedRenderGraphCompiler.compile(graph());
        var registry = new ResourceRegistry<String>();
        var allocations = TransientResourceAllocator.allocate(
                TransientResourcePlanner.plan(compiled), registry,
                new TransientResourceAllocator.ResourceFactory<>() {
                    @Override public String create(RenderResourceDescriptor descriptor) {
                        return "transient";
                    }
                    @Override public void destroy(String value) {}
                });
        var released = new ArrayList<String>();
        var scope = RenderGraphExecutor.executeScoped(compiled, allocations,
                (version, descriptor) -> new ResourceLease<>(version.resourceId(), () -> {
                    released.add(version.resourceId());
                    throw new AssertionError("release failed: " + version.resourceId());
                }),
                context -> {});

        var failure = assertThrows(IllegalStateException.class, scope::close);
        assertEquals(2, failure.getSuppressed().length);
        assertEquals(List.of("test:result", "test:scene"), released);
        allocations.close();
        registry.close();
    }

    @Test
    void preservesPassFailureAndSuppressesLeaseCleanupFailure() {
        var compiled = VersionedRenderGraphCompiler.compile(graph());
        var registry = new ResourceRegistry<String>();
        var allocations = TransientResourceAllocator.allocate(
                TransientResourcePlanner.plan(compiled), registry,
                new TransientResourceAllocator.ResourceFactory<>() {
                    @Override public String create(RenderResourceDescriptor descriptor) {
                        return "transient";
                    }
                    @Override public void destroy(String value) {}
                });
        var primary = new IllegalStateException("render pass failed");
        var cleanup = new IllegalStateException("lease cleanup failed");

        var thrown = assertThrows(IllegalStateException.class, () -> RenderGraphExecutor.execute(
                compiled, allocations,
                (version, descriptor) -> new ResourceLease<>("scene", () -> { throw cleanup; }),
                context -> { throw primary; }));

        assertEquals(primary, thrown);
        assertEquals(List.of(cleanup), List.of(thrown.getSuppressed()));
        allocations.close();
        registry.close();
    }
}
