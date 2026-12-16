package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.BufferResourceDescriptor;
import dev.chunkover.shandy.api.RenderResourceDescriptor;
import dev.chunkover.shandy.api.UnifiedRenderGraph;
import dev.chunkover.shandy.api.UnifiedRenderGraphCompiler;
import dev.chunkover.shandy.api.VersionedBufferGraph;
import dev.chunkover.shandy.api.VersionedRenderGraph;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class UnifiedRenderGraphRuntimeTest {
    @Test
    void mergesTextureAndBufferPassesIntoOneSchedule() {
        var texture = new RenderResourceDescriptor("test:color", RenderResourceDescriptor.Format.RGBA8,
                64, 64, 1, Set.of(RenderResourceDescriptor.Usage.SAMPLED,
                        RenderResourceDescriptor.Usage.COLOR_ATTACHMENT),
                RenderResourceDescriptor.Ownership.PERSISTENT);
        var textureProduce = new VersionedRenderGraph.Pass("test:produce", List.of(), List.of(
                new VersionedRenderGraph.OutputSlot("color",
                        new VersionedRenderGraph.ResourceVersion("test:color", 1),
                        VersionedRenderGraph.SlotType.anyColor())));
        var textureConsume = new VersionedRenderGraph.Pass("test:consume", List.of(
                new VersionedRenderGraph.InputSlot("color",
                        new VersionedRenderGraph.ResourceVersion("test:color", 1),
                        VersionedRenderGraph.SlotType.anyColor())), List.of());

        var buffer = new BufferResourceDescriptor("test:data", 256, 16,
                Set.of(BufferResourceDescriptor.Usage.COPY_SOURCE,
                        BufferResourceDescriptor.Usage.COPY_DESTINATION),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var bufferProduce = new VersionedBufferGraph.Pass("test:produce",
                VersionedBufferGraph.PassKind.TRANSFER, List.of(), List.of(
                new VersionedBufferGraph.OutputSlot("data",
                        new VersionedBufferGraph.BufferVersion("test:data", 1),
                        VersionedBufferGraph.WriteAccess.COPY_DESTINATION)));
        var bufferConsume = new VersionedBufferGraph.Pass("test:consume",
                VersionedBufferGraph.PassKind.TRANSFER, List.of(
                new VersionedBufferGraph.InputSlot("data",
                        new VersionedBufferGraph.BufferVersion("test:data", 1),
                        VersionedBufferGraph.ReadAccess.COPY_SOURCE)), List.of());

        var unified = new UnifiedRenderGraph(
                new VersionedRenderGraph(List.of(texture), List.of(textureConsume, textureProduce)),
                new VersionedBufferGraph(List.of(buffer), List.of(bufferConsume, bufferProduce)));
        var compiled = UnifiedRenderGraphCompiler.compile(unified);
        assertEquals(List.of("test:produce", "test:consume"),
                compiled.orderedPasses().stream().map(UnifiedRenderGraphCompiler.Pass::id).toList());
        assertTrue(compiled.orderedPasses().getFirst().texturePass().isPresent());
        assertTrue(compiled.orderedPasses().getFirst().bufferPass().isPresent());
    }

    @Test
    void executesMixedSlotsInMergedOrderAndRetainsBothResourceLeases() {
        var texture = new RenderResourceDescriptor("test:color", RenderResourceDescriptor.Format.RGBA8,
                32, 32, 1, Set.of(RenderResourceDescriptor.Usage.SAMPLED,
                        RenderResourceDescriptor.Usage.COLOR_ATTACHMENT),
                RenderResourceDescriptor.Ownership.PERSISTENT);
        var textureProduce = new VersionedRenderGraph.Pass("test:produce", List.of(), List.of(
                new VersionedRenderGraph.OutputSlot("color",
                        new VersionedRenderGraph.ResourceVersion("test:color", 1),
                        VersionedRenderGraph.SlotType.anyColor())));
        var textureConsume = new VersionedRenderGraph.Pass("test:consume", List.of(
                new VersionedRenderGraph.InputSlot("color",
                        new VersionedRenderGraph.ResourceVersion("test:color", 1),
                        VersionedRenderGraph.SlotType.anyColor())), List.of());
        var buffer = new BufferResourceDescriptor("test:data", 256, 16,
                Set.of(BufferResourceDescriptor.Usage.COPY_SOURCE,
                        BufferResourceDescriptor.Usage.COPY_DESTINATION),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var bufferProduce = new VersionedBufferGraph.Pass("test:produce",
                VersionedBufferGraph.PassKind.TRANSFER, List.of(), List.of(
                new VersionedBufferGraph.OutputSlot("data",
                        new VersionedBufferGraph.BufferVersion("test:data", 1),
                        VersionedBufferGraph.WriteAccess.COPY_DESTINATION)));
        var bufferConsume = new VersionedBufferGraph.Pass("test:consume",
                VersionedBufferGraph.PassKind.TRANSFER, List.of(
                new VersionedBufferGraph.InputSlot("data",
                        new VersionedBufferGraph.BufferVersion("test:data", 1),
                        VersionedBufferGraph.ReadAccess.COPY_SOURCE)), List.of());
        var compiled = UnifiedRenderGraphCompiler.compile(new UnifiedRenderGraph(
                new VersionedRenderGraph(List.of(texture), List.of(textureConsume, textureProduce)),
                new VersionedBufferGraph(List.of(buffer), List.of(bufferConsume, bufferProduce))));

        var registry = new ResourceRegistry<Object>();
        Object textureValue = new Object(), bufferValue = new Object();
        AtomicInteger destroyed = new AtomicInteger();
        var textureHandle = registry.register("test:texture", ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT, textureValue, destroyed::incrementAndGet);
        var bufferHandle = registry.register("test:buffer", ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT, bufferValue, destroyed::incrementAndGet);
        List<String> order = new java.util.ArrayList<>();

        var scope = UnifiedRenderGraphExecutor.executeScoped(compiled, null, null,
                (version, descriptor) -> registry.acquire(textureHandle),
                (version, descriptor) -> registry.acquire(bufferHandle),
                context -> {
                    order.add(context.pass().id());
                    if (context.pass().id().equals("test:produce")) {
                        assertSame(textureValue, context.textureOutput("color").value());
                        assertSame(bufferValue, context.bufferOutput("data").value());
                    } else {
                        assertSame(textureValue, context.textureInput("color").value());
                        assertSame(bufferValue, context.bufferInput("data").value());
                    }
                });
        assertEquals(List.of("test:produce", "test:consume"), order);
        assertEquals(2, scope.result().executedPasses());
        registry.unregister(textureHandle);
        registry.unregister(bufferHandle);
        assertEquals(0, destroyed.get());
        scope.close();
        assertEquals(2, destroyed.get());
        registry.close();
    }




    @Test
    void rejectsMixedPassesWithIncompatibleExecutionKinds() {
        var texture = new RenderResourceDescriptor("test:color", RenderResourceDescriptor.Format.RGBA8,
                16, 16, 1, Set.of(RenderResourceDescriptor.Usage.COLOR_ATTACHMENT,
                        RenderResourceDescriptor.Usage.SAMPLED),
                RenderResourceDescriptor.Ownership.PERSISTENT);
        var texturePass = new VersionedRenderGraph.Pass("test:mixed", List.of(), List.of(
                new VersionedRenderGraph.OutputSlot("color",
                        new VersionedRenderGraph.ResourceVersion("test:color", 1),
                        VersionedRenderGraph.SlotType.anyColor())));
        var buffer = new BufferResourceDescriptor("test:data", 128, 16,
                Set.of(BufferResourceDescriptor.Usage.COPY_DESTINATION),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var bufferPass = new VersionedBufferGraph.Pass("test:mixed",
                VersionedBufferGraph.PassKind.TRANSFER, List.of(), List.of(
                new VersionedBufferGraph.OutputSlot("data",
                        new VersionedBufferGraph.BufferVersion("test:data", 1),
                        VersionedBufferGraph.WriteAccess.COPY_DESTINATION)));
        assertThrows(IllegalArgumentException.class, () -> UnifiedRenderGraphCompiler.compile(
                new UnifiedRenderGraph(
                        new VersionedRenderGraph(List.of(texture), List.of(texturePass)),
                        new VersionedBufferGraph(List.of(buffer), List.of(bufferPass)))));
    }

    @Test
    void replansTransientTextureLifetimesAgainstMergedCrossDomainOrder() {
        var a = new RenderResourceDescriptor("test:a", RenderResourceDescriptor.Format.RGBA8,
                16, 16, 1, Set.of(RenderResourceDescriptor.Usage.SAMPLED,
                        RenderResourceDescriptor.Usage.COLOR_ATTACHMENT),
                RenderResourceDescriptor.Ownership.TRANSIENT);
        var b = new RenderResourceDescriptor("test:b", RenderResourceDescriptor.Format.RGBA8,
                16, 16, 1, Set.of(RenderResourceDescriptor.Usage.SAMPLED,
                        RenderResourceDescriptor.Usage.COLOR_ATTACHMENT),
                RenderResourceDescriptor.Ownership.TRANSIENT);
        var textureGraph = new VersionedRenderGraph(List.of(a, b), List.of(
                new VersionedRenderGraph.Pass("test:a_produce_a", List.of(), List.of(
                        new VersionedRenderGraph.OutputSlot("a",
                                new VersionedRenderGraph.ResourceVersion("test:a", 1),
                                VersionedRenderGraph.SlotType.anyColor()))),
                new VersionedRenderGraph.Pass("test:b_consume_a", List.of(
                        new VersionedRenderGraph.InputSlot("a",
                                new VersionedRenderGraph.ResourceVersion("test:a", 1),
                                VersionedRenderGraph.SlotType.anyColor())), List.of()),
                new VersionedRenderGraph.Pass("test:z_produce_b", List.of(), List.of(
                        new VersionedRenderGraph.OutputSlot("b",
                                new VersionedRenderGraph.ResourceVersion("test:b", 1),
                                VersionedRenderGraph.SlotType.anyColor()))),
                new VersionedRenderGraph.Pass("test:zz_consume_b", List.of(
                        new VersionedRenderGraph.InputSlot("b",
                                new VersionedRenderGraph.ResourceVersion("test:b", 1),
                                VersionedRenderGraph.SlotType.anyColor())), List.of())));

        var signal = new BufferResourceDescriptor("test:signal", 128, 16,
                Set.of(BufferResourceDescriptor.Usage.COPY_SOURCE,
                        BufferResourceDescriptor.Usage.COPY_DESTINATION),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var bufferGraph = new VersionedBufferGraph(List.of(signal), List.of(
                new VersionedBufferGraph.Pass("test:z_produce_b", VersionedBufferGraph.PassKind.TRANSFER,
                        List.of(), List.of(new VersionedBufferGraph.OutputSlot("signal",
                                new VersionedBufferGraph.BufferVersion("test:signal", 1),
                                VersionedBufferGraph.WriteAccess.COPY_DESTINATION))),
                new VersionedBufferGraph.Pass("test:b_consume_a", VersionedBufferGraph.PassKind.TRANSFER,
                        List.of(new VersionedBufferGraph.InputSlot("signal",
                                new VersionedBufferGraph.BufferVersion("test:signal", 1),
                                VersionedBufferGraph.ReadAccess.COPY_SOURCE)), List.of())));

        var prepared = UnifiedRenderGraphRuntime.prepare(new UnifiedRenderGraph(textureGraph, bufferGraph));
        assertEquals(List.of("test:a_produce_a", "test:z_produce_b",
                        "test:b_consume_a", "test:zz_consume_b"),
                prepared.compiled().orderedPasses().stream()
                        .map(UnifiedRenderGraphCompiler.Pass::id).toList());
        assertEquals(2, prepared.textureAllocationPlan().allocations().size(),
                "A and B overlap in the merged schedule and must not alias");
    }

    @Test
    void textureOnlyUnifiedGraphDoesNotRequireBufferBackendCapability() {
        var texture = new RenderResourceDescriptor("test:color", RenderResourceDescriptor.Format.RGBA8,
                16, 16, 1, Set.of(RenderResourceDescriptor.Usage.SAMPLED,
                        RenderResourceDescriptor.Usage.COLOR_ATTACHMENT),
                RenderResourceDescriptor.Ownership.PERSISTENT);
        var pass = new VersionedRenderGraph.Pass("test:render", List.of(), List.of(
                new VersionedRenderGraph.OutputSlot("color",
                        new VersionedRenderGraph.ResourceVersion("test:color", 1),
                        VersionedRenderGraph.SlotType.anyColor())));
        var prepared = UnifiedRenderGraphRuntime.prepare(new UnifiedRenderGraph(
                new VersionedRenderGraph(List.of(texture), List.of(pass)),
                new VersionedBufferGraph(List.of(), List.of())));
        assertFalse(prepared.requiredCapabilities().contains(RenderCapability.BUFFER_RESOURCES));
    }

    @Test
    void detectsCyclesIntroducedBySharedCrossDomainPassIds() {
        var texture = new RenderResourceDescriptor("test:color", RenderResourceDescriptor.Format.RGBA8,
                16, 16, 1, Set.of(RenderResourceDescriptor.Usage.SAMPLED,
                        RenderResourceDescriptor.Usage.COLOR_ATTACHMENT),
                RenderResourceDescriptor.Ownership.PERSISTENT);
        var textureA = new VersionedRenderGraph.Pass("test:a", List.of(), List.of(
                new VersionedRenderGraph.OutputSlot("color",
                        new VersionedRenderGraph.ResourceVersion("test:color", 1),
                        VersionedRenderGraph.SlotType.anyColor())));
        var textureB = new VersionedRenderGraph.Pass("test:b", List.of(
                new VersionedRenderGraph.InputSlot("color",
                        new VersionedRenderGraph.ResourceVersion("test:color", 1),
                        VersionedRenderGraph.SlotType.anyColor())), List.of());
        var buffer = new BufferResourceDescriptor("test:data", 128, 16,
                Set.of(BufferResourceDescriptor.Usage.COPY_SOURCE,
                        BufferResourceDescriptor.Usage.COPY_DESTINATION),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var bufferB = new VersionedBufferGraph.Pass("test:b", VersionedBufferGraph.PassKind.TRANSFER,
                List.of(), List.of(new VersionedBufferGraph.OutputSlot("data",
                        new VersionedBufferGraph.BufferVersion("test:data", 1),
                        VersionedBufferGraph.WriteAccess.COPY_DESTINATION)));
        var bufferA = new VersionedBufferGraph.Pass("test:a", VersionedBufferGraph.PassKind.TRANSFER,
                List.of(new VersionedBufferGraph.InputSlot("data",
                        new VersionedBufferGraph.BufferVersion("test:data", 1),
                        VersionedBufferGraph.ReadAccess.COPY_SOURCE)), List.of());
        assertThrows(IllegalArgumentException.class, () -> UnifiedRenderGraphCompiler.compile(
                new UnifiedRenderGraph(
                        new VersionedRenderGraph(List.of(texture), List.of(textureA, textureB)),
                        new VersionedBufferGraph(List.of(buffer), List.of(bufferA, bufferB)))));
    }
}
