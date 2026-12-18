package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.BufferResourceDescriptor;
import dev.chunkover.shandy.api.RenderResourceDescriptor;
import dev.chunkover.shandy.api.UnifiedRenderGraph;
import dev.chunkover.shandy.api.UnifiedRenderGraphCompiler;
import dev.chunkover.shandy.api.VersionedBufferGraph;
import dev.chunkover.shandy.api.VersionedRenderGraph;
import dev.chunkover.shandy.api.TextureBarrierPlanner;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class UnifiedRenderGraphRuntimeTest {
    @Test
    void mergesTextureAndBufferPassesIntoOneSchedule() {
        var texture = color("test:color", RenderResourceDescriptor.Ownership.PERSISTENT);
        var textureProduce = textureOutput("test:produce", "test:color", 1);
        var textureConsume = textureInput("test:consume", "test:color", 1);

        var buffer = new BufferResourceDescriptor("test:data", 256, 16,
                Set.of(BufferResourceDescriptor.Usage.UNIFORM),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var bufferConsume = new VersionedBufferGraph.Pass("test:consume",
                VersionedBufferGraph.PassKind.GRAPHICS, List.of(new VersionedBufferGraph.InputSlot("data",
                new VersionedBufferGraph.BufferVersion("test:data", 0),
                VersionedBufferGraph.ReadAccess.UNIFORM)), List.of());

        var unified = new UnifiedRenderGraph(
                new VersionedRenderGraph(List.of(texture), List.of(textureConsume, textureProduce)),
                new VersionedBufferGraph(List.of(buffer), List.of(bufferConsume)));
        var compiled = UnifiedRenderGraphCompiler.compile(unified);
        assertEquals(List.of("test:produce", "test:consume"),
                compiled.orderedPasses().stream().map(UnifiedRenderGraphCompiler.Pass::id).toList());
        assertTrue(compiled.orderedPasses().getFirst().texturePass().isPresent());
        assertTrue(compiled.orderedPasses().getLast().texturePass().isPresent());
        assertTrue(compiled.orderedPasses().getLast().bufferPass().isPresent());
    }

    @Test
    void executesMixedSlotsInMergedOrderAndRetainsBothResourceLeases() {
        var texture = color("test:color", RenderResourceDescriptor.Ownership.PERSISTENT);
        var textureProduce = textureOutput("test:produce", "test:color", 1);
        var textureConsume = textureInput("test:consume", "test:color", 1);
        var buffer = new BufferResourceDescriptor("test:data", 256, 16,
                Set.of(BufferResourceDescriptor.Usage.UNIFORM),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var bufferConsume = new VersionedBufferGraph.Pass("test:consume",
                VersionedBufferGraph.PassKind.GRAPHICS, List.of(new VersionedBufferGraph.InputSlot("data",
                new VersionedBufferGraph.BufferVersion("test:data", 0),
                VersionedBufferGraph.ReadAccess.UNIFORM)), List.of());
        var compiled = UnifiedRenderGraphCompiler.compile(new UnifiedRenderGraph(
                new VersionedRenderGraph(List.of(texture), List.of(textureConsume, textureProduce)),
                new VersionedBufferGraph(List.of(buffer), List.of(bufferConsume))));

        var registry = new ResourceRegistry<Object>();
        TestTexture textureValue = new TestTexture();
        NativeBufferResourceAccess bufferValue = new TestBuffer();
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
                        assertSame(textureValue.view(), context.textureOutput("color").view());
                    } else {
                        assertSame(textureValue, context.textureInput("color").value());
                        assertSame(textureValue.view(), context.textureInput("color").view());
                        assertSame(bufferValue, context.bufferInput("data").value());
                        assertEquals(256, context.bufferInput("data").access().size());
                        assertSame(bufferValue.nativeBuffer(), context.bufferInput("data").nativeBuffer());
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
    void detachedGraphLeasesRemainAliveUntilGpuRetirementActionRuns() {
        var descriptor = color("test:color", RenderResourceDescriptor.Ownership.PERSISTENT);
        var compiled = UnifiedRenderGraphCompiler.compile(new UnifiedRenderGraph(
                new VersionedRenderGraph(List.of(descriptor),
                        List.of(textureOutput("test:produce", "test:color", 1))),
                new VersionedBufferGraph(List.of(), List.of())));
        var registry = new ResourceRegistry<Object>();
        var value = new TestTexture();
        AtomicInteger destroyed = new AtomicInteger();
        var handle = registry.register("test:texture", ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT, value, destroyed::incrementAndGet);
        var scope = UnifiedRenderGraphExecutor.executeScoped(compiled, null, null,
                (version, resource) -> registry.acquire(handle),
                (version, resource) -> { throw new AssertionError("No buffer resource expected"); },
                context -> assertSame(value, context.textureOutput("color").value()));

        Runnable retireAfterGpuCompletion = scope.detachLeaseRelease();
        registry.unregister(handle);
        assertEquals(0, destroyed.get(), "Detached scope must retain the resource after unregister");
        scope.close();
        assertEquals(0, destroyed.get(), "Closing a detached scope must not release transferred leases");
        retireAfterGpuCompletion.run();
        assertEquals(1, destroyed.get());
        retireAfterGpuCompletion.run();
        assertEquals(1, destroyed.get(), "Retirement action must be idempotent");
        registry.close();
    }

    @Test
    void descriptorLeaseForkSurvivesGraphScopeRetirement() {
        var descriptor = color("test:color", RenderResourceDescriptor.Ownership.PERSISTENT);
        var compiled = UnifiedRenderGraphCompiler.compile(new UnifiedRenderGraph(
                new VersionedRenderGraph(List.of(descriptor),
                        List.of(textureOutput("test:produce", "test:color", 1))),
                new VersionedBufferGraph(List.of(), List.of())));
        var registry = new ResourceRegistry<Object>();
        var value = new TestTexture();
        AtomicInteger destroyed = new AtomicInteger();
        var handle = registry.register("test:texture", ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT, value, destroyed::incrementAndGet);
        var retained = new java.util.concurrent.atomic.AtomicReference<ResourceLease<Object>>();
        var scope = UnifiedRenderGraphExecutor.executeScoped(compiled, null, null,
                (version, resource) -> registry.acquire(handle),
                (version, resource) -> { throw new AssertionError("No buffer resource expected"); },
                context -> retained.set(context.textureOutput("color").retainLease()));

        registry.unregister(handle);
        scope.close();
        assertEquals(0, destroyed.get(), "Descriptor-owned lease must outlive the graph execution scope");
        assertSame(value, retained.get().value());
        retained.get().close();
        assertEquals(1, destroyed.get());
        registry.close();
    }
    @Test
    void descriptorBufferLeaseForkSurvivesGraphScopeRetirement() {
        var descriptor = new BufferResourceDescriptor("test:data", 256, 16,
                Set.of(BufferResourceDescriptor.Usage.UNIFORM), BufferResourceDescriptor.Lifetime.PERSISTENT);
        var pass = new VersionedBufferGraph.Pass("test:consume", VersionedBufferGraph.PassKind.GRAPHICS,
                List.of(new VersionedBufferGraph.InputSlot("data",
                        new VersionedBufferGraph.BufferVersion("test:data", 0),
                        VersionedBufferGraph.ReadAccess.UNIFORM)), List.of());
        var compiled = UnifiedRenderGraphCompiler.compile(new UnifiedRenderGraph(
                new VersionedRenderGraph(List.of(), List.of()),
                new VersionedBufferGraph(List.of(descriptor), List.of(pass))));
        var registry = new ResourceRegistry<Object>();
        NativeBufferResourceAccess value = new TestBuffer();
        AtomicInteger destroyed = new AtomicInteger();
        var handle = registry.register("test:buffer", ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT, value, destroyed::incrementAndGet);
        var retained = new java.util.concurrent.atomic.AtomicReference<ResourceLease<Object>>();
        var scope = UnifiedRenderGraphExecutor.executeScoped(compiled, null, null,
                (version, resource) -> { throw new AssertionError("No texture resource expected"); },
                (version, resource) -> registry.acquire(handle),
                context -> retained.set(context.bufferInput("data").retainLease()));

        registry.unregister(handle);
        scope.close();
        assertEquals(0, destroyed.get(), "Descriptor-owned buffer lease must outlive the graph scope");
        assertSame(value, retained.get().value());
        retained.get().close();
        assertEquals(1, destroyed.get());
        registry.close();
    }
    @Test
    void rejectsMixedPassesWithIncompatibleExecutionKinds() {
        var texture = color("test:color", RenderResourceDescriptor.Ownership.PERSISTENT);
        var texturePass = textureOutput("test:mixed", "test:color", 1);
        var sourceBuffer = new BufferResourceDescriptor("test:source", 128, 16,
                Set.of(BufferResourceDescriptor.Usage.COPY_SOURCE),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var buffer = new BufferResourceDescriptor("test:data", 128, 16,
                Set.of(BufferResourceDescriptor.Usage.COPY_DESTINATION),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var bufferPass = new VersionedBufferGraph.Pass("test:mixed",
                VersionedBufferGraph.PassKind.TRANSFER, List.of(new VersionedBufferGraph.InputSlot("source",
                new VersionedBufferGraph.BufferVersion("test:source", 0),
                VersionedBufferGraph.ReadAccess.COPY_SOURCE)), List.of(
                new VersionedBufferGraph.OutputSlot("data",
                        new VersionedBufferGraph.BufferVersion("test:data", 1),
                        VersionedBufferGraph.WriteAccess.COPY_DESTINATION)));
        assertThrows(IllegalArgumentException.class, () -> UnifiedRenderGraphCompiler.compile(
                new UnifiedRenderGraph(
                        new VersionedRenderGraph(List.of(texture), List.of(texturePass)),
                        new VersionedBufferGraph(List.of(sourceBuffer, buffer), List.of(bufferPass)))));
    }

    @Test
    void replansTransientTextureLifetimesAgainstMergedCrossDomainOrder() {
        var a = new RenderResourceDescriptor("test:a", RenderResourceDescriptor.Format.RGBA8,
                16, 16, 1, Set.of(RenderResourceDescriptor.Usage.STORAGE),
                RenderResourceDescriptor.Ownership.TRANSIENT);
        var b = new RenderResourceDescriptor("test:b", RenderResourceDescriptor.Format.RGBA8,
                16, 16, 1, Set.of(RenderResourceDescriptor.Usage.STORAGE),
                RenderResourceDescriptor.Ownership.TRANSIENT);
        var textureGraph = new VersionedRenderGraph(List.of(a, b), List.of(
                new VersionedRenderGraph.Pass("test:a_produce_a", List.of(), List.of(
                        new VersionedRenderGraph.OutputSlot("a",
                                new VersionedRenderGraph.ResourceVersion("test:a", 1),
                                VersionedRenderGraph.SlotType.anyColor(),
                                VersionedRenderGraph.AttachmentOps.storageWrite())),
                        VersionedRenderGraph.PassKind.COMPUTE),
                new VersionedRenderGraph.Pass("test:b_consume_a", List.of(
                        new VersionedRenderGraph.InputSlot("a",
                                new VersionedRenderGraph.ResourceVersion("test:a", 1),
                                VersionedRenderGraph.SlotType.anyColor(),
                                VersionedRenderGraph.InputAccess.STORAGE_READ)), List.of(),
                        VersionedRenderGraph.PassKind.COMPUTE),
                new VersionedRenderGraph.Pass("test:z_produce_b", List.of(), List.of(
                        new VersionedRenderGraph.OutputSlot("b",
                                new VersionedRenderGraph.ResourceVersion("test:b", 1),
                                VersionedRenderGraph.SlotType.anyColor(),
                                VersionedRenderGraph.AttachmentOps.storageWrite())),
                        VersionedRenderGraph.PassKind.COMPUTE),
                new VersionedRenderGraph.Pass("test:zz_consume_b", List.of(
                        new VersionedRenderGraph.InputSlot("b",
                                new VersionedRenderGraph.ResourceVersion("test:b", 1),
                                VersionedRenderGraph.SlotType.anyColor(),
                                VersionedRenderGraph.InputAccess.STORAGE_READ)), List.of(),
                        VersionedRenderGraph.PassKind.COMPUTE)));

        var signal = new BufferResourceDescriptor("test:signal", 128, 16,
                Set.of(BufferResourceDescriptor.Usage.STORAGE),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var bufferGraph = new VersionedBufferGraph(List.of(signal), List.of(
                new VersionedBufferGraph.Pass("test:z_produce_b", VersionedBufferGraph.PassKind.COMPUTE,
                        List.of(), List.of(new VersionedBufferGraph.OutputSlot("signal",
                                new VersionedBufferGraph.BufferVersion("test:signal", 1),
                                VersionedBufferGraph.WriteAccess.STORAGE))),
                new VersionedBufferGraph.Pass("test:b_consume_a", VersionedBufferGraph.PassKind.COMPUTE,
                        List.of(new VersionedBufferGraph.InputSlot("signal",
                                new VersionedBufferGraph.BufferVersion("test:signal", 1),
                                VersionedBufferGraph.ReadAccess.STORAGE)), List.of())));

        var prepared = UnifiedRenderGraphRuntime.prepare(new UnifiedRenderGraph(textureGraph, bufferGraph));
        assertEquals(List.of("test:a_produce_a", "test:z_produce_b",
                        "test:b_consume_a", "test:zz_consume_b"),
                prepared.compiled().orderedPasses().stream()
                        .map(UnifiedRenderGraphCompiler.Pass::id).toList());
        assertEquals(2, prepared.textureAllocationPlan().allocations().size(),
                "A and B overlap in the merged schedule and must not alias");
        var barrier = prepared.bufferBarrierPlan().beforePass("test:b_consume_a").getFirst();
        assertEquals("test:z_produce_b", barrier.producerPass());
        assertEquals(dev.chunkover.shandy.api.BufferBarrierPlanner.Access.SHADER_WRITE,
                barrier.sourceAccess());
        assertEquals(dev.chunkover.shandy.api.BufferBarrierPlanner.Access.SHADER_READ,
                barrier.destinationAccess());
    }

    @Test
    void derivesTextureBarrierPlanFromMergedUnifiedPassOrder() {
        var color = new RenderResourceDescriptor("test:color", RenderResourceDescriptor.Format.RGBA8,
                16, 16, 1,
                Set.of(RenderResourceDescriptor.Usage.COLOR_ATTACHMENT, RenderResourceDescriptor.Usage.SAMPLED),
                RenderResourceDescriptor.Ownership.PERSISTENT);
        var write = new VersionedRenderGraph.Pass("test:write_color", List.of(), List.of(
                new VersionedRenderGraph.OutputSlot("color",
                        new VersionedRenderGraph.ResourceVersion("test:color", 1),
                        VersionedRenderGraph.SlotType.anyColor())));
        var read = new VersionedRenderGraph.Pass("test:read_color", List.of(
                new VersionedRenderGraph.InputSlot("color",
                        new VersionedRenderGraph.ResourceVersion("test:color", 1),
                        VersionedRenderGraph.SlotType.anyColor())), List.of());
        var signal = new BufferResourceDescriptor("test:signal", 128, 16,
                Set.of(BufferResourceDescriptor.Usage.UNIFORM),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var bridge = new VersionedBufferGraph.Pass("test:read_color",
                VersionedBufferGraph.PassKind.GRAPHICS,
                List.of(new VersionedBufferGraph.InputSlot("signal",
                        new VersionedBufferGraph.BufferVersion("test:signal", 0),
                        VersionedBufferGraph.ReadAccess.UNIFORM)), List.of());

        var prepared = UnifiedRenderGraphRuntime.prepare(new UnifiedRenderGraph(
                new VersionedRenderGraph(List.of(color), List.of(read, write)),
                new VersionedBufferGraph(List.of(signal), List.of(bridge))));
        var barrier = prepared.textureBarrierPlan().beforePass("test:read_color").getFirst();
        assertEquals("test:write_color", barrier.producerPass());
        assertEquals(TextureBarrierPlanner.Layout.COLOR_ATTACHMENT_OPTIMAL, barrier.oldLayout());
        assertEquals(TextureBarrierPlanner.Layout.SHADER_READ_ONLY_OPTIMAL, barrier.newLayout());
    }

    @Test
    void textureOnlyUnifiedGraphDoesNotRequireBufferBackendCapability() {
        var texture = color("test:color", RenderResourceDescriptor.Ownership.PERSISTENT);
        var pass = textureOutput("test:render", "test:color", 1);
        var prepared = UnifiedRenderGraphRuntime.prepare(new UnifiedRenderGraph(
                new VersionedRenderGraph(List.of(texture), List.of(pass)),
                new VersionedBufferGraph(List.of(), List.of())));
        assertFalse(prepared.requiredCapabilities().contains(RenderCapability.BUFFER_RESOURCES));
    }

    @Test
    void detectsCyclesIntroducedBySharedCrossDomainPassIds() {
        var texture = new RenderResourceDescriptor("test:color", RenderResourceDescriptor.Format.RGBA8,
                16, 16, 1, Set.of(RenderResourceDescriptor.Usage.STORAGE),
                RenderResourceDescriptor.Ownership.PERSISTENT);
        var textureA = new VersionedRenderGraph.Pass("test:a", List.of(), List.of(
                new VersionedRenderGraph.OutputSlot("color",
                        new VersionedRenderGraph.ResourceVersion("test:color", 1),
                        VersionedRenderGraph.SlotType.anyColor(),
                        VersionedRenderGraph.AttachmentOps.storageWrite())),
                VersionedRenderGraph.PassKind.COMPUTE);
        var textureB = new VersionedRenderGraph.Pass("test:b", List.of(
                new VersionedRenderGraph.InputSlot("color",
                        new VersionedRenderGraph.ResourceVersion("test:color", 1),
                        VersionedRenderGraph.SlotType.anyColor(),
                        VersionedRenderGraph.InputAccess.STORAGE_READ)), List.of(),
                VersionedRenderGraph.PassKind.COMPUTE);
        var buffer = new BufferResourceDescriptor("test:data", 128, 16,
                Set.of(BufferResourceDescriptor.Usage.STORAGE),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var bufferB = new VersionedBufferGraph.Pass("test:b", VersionedBufferGraph.PassKind.COMPUTE,
                List.of(), List.of(new VersionedBufferGraph.OutputSlot("data",
                        new VersionedBufferGraph.BufferVersion("test:data", 1),
                        VersionedBufferGraph.WriteAccess.STORAGE)));
        var bufferA = new VersionedBufferGraph.Pass("test:a", VersionedBufferGraph.PassKind.COMPUTE,
                List.of(new VersionedBufferGraph.InputSlot("data",
                        new VersionedBufferGraph.BufferVersion("test:data", 1),
                        VersionedBufferGraph.ReadAccess.STORAGE)), List.of());
        assertThrows(IllegalArgumentException.class, () -> UnifiedRenderGraphCompiler.compile(
                new UnifiedRenderGraph(
                        new VersionedRenderGraph(List.of(texture), List.of(textureA, textureB)),
                        new VersionedBufferGraph(List.of(buffer), List.of(bufferA, bufferB)))));
    }




    @Test
    void recordsStandaloneWholeBufferTransferPass() {
        var sourceDescriptor = new BufferResourceDescriptor("test:source", 4, 4,
                Set.of(BufferResourceDescriptor.Usage.COPY_SOURCE),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var destinationDescriptor = new BufferResourceDescriptor("test:destination", 4, 4,
                Set.of(BufferResourceDescriptor.Usage.COPY_DESTINATION),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var transfer = new VersionedBufferGraph.Pass("test:copy", VersionedBufferGraph.PassKind.TRANSFER,
                List.of(new VersionedBufferGraph.InputSlot("source",
                        new VersionedBufferGraph.BufferVersion("test:source", 0),
                        VersionedBufferGraph.ReadAccess.COPY_SOURCE)),
                List.of(new VersionedBufferGraph.OutputSlot("destination",
                        new VersionedBufferGraph.BufferVersion("test:destination", 1),
                        VersionedBufferGraph.WriteAccess.COPY_DESTINATION)));
        var compiled = UnifiedRenderGraphCompiler.compile(new UnifiedRenderGraph(
                new VersionedRenderGraph(List.of(), List.of()),
                new VersionedBufferGraph(List.of(sourceDescriptor, destinationDescriptor), List.of(transfer))));

        var registry = new ResourceRegistry<Object>();
        var source = new TransferBuffer(new byte[] { 1, 2, 3, 4 });
        var destination = new TransferBuffer(new byte[4]);
        var sourceHandle = registry.register("test:source", ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT, source, () -> {});
        var destinationHandle = registry.register("test:destination", ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT, destination, () -> {});

        var scope = UnifiedRenderGraphExecutor.executeScoped(compiled, null, null,
                (version, descriptor) -> { throw new AssertionError("No texture resources expected"); },
                (version, descriptor) -> registry.acquire(
                        version.resourceId().equals("test:source") ? sourceHandle : destinationHandle),
                UnifiedRenderGraphExecutor::recordBufferTransfer);
        assertEquals(1, scope.result().executedPasses());
        assertArrayEquals(new byte[] { 1, 2, 3, 4 }, destination.bytes);
        scope.close();
        registry.close();
    }


    @Test
    void recordsSubrangeBufferTransferFromDeclaredRegion() {
        var sourceDescriptor = new BufferResourceDescriptor("test:source_range", 8, 4,
                Set.of(BufferResourceDescriptor.Usage.COPY_SOURCE),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var destinationDescriptor = new BufferResourceDescriptor("test:destination_range", 8, 4,
                Set.of(BufferResourceDescriptor.Usage.COPY_DESTINATION),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var transfer = new VersionedBufferGraph.Pass("test:copy_range",
                VersionedBufferGraph.PassKind.TRANSFER,
                List.of(new VersionedBufferGraph.InputSlot("source",
                        new VersionedBufferGraph.BufferVersion("test:source_range", 0),
                        VersionedBufferGraph.ReadAccess.COPY_SOURCE)),
                List.of(new VersionedBufferGraph.OutputSlot("destination",
                        new VersionedBufferGraph.BufferVersion("test:destination_range", 1),
                        VersionedBufferGraph.WriteAccess.COPY_DESTINATION)),
                java.util.Optional.of(new VersionedBufferGraph.TransferRegion(2, 3, 3)));
        var compiled = UnifiedRenderGraphCompiler.compile(new UnifiedRenderGraph(
                new VersionedRenderGraph(List.of(), List.of()),
                new VersionedBufferGraph(List.of(sourceDescriptor, destinationDescriptor), List.of(transfer))));

        var registry = new ResourceRegistry<Object>();
        var source = new TransferBuffer(new byte[] { 1, 2, 3, 4, 5, 6, 7, 8 });
        var destination = new TransferBuffer(new byte[8]);
        var sourceHandle = registry.register("test:source_range", ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT, source, () -> {});
        var destinationHandle = registry.register("test:destination_range", ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT, destination, () -> {});
        var scope = UnifiedRenderGraphExecutor.executeScoped(compiled, null, null,
                (version, descriptor) -> { throw new AssertionError("No texture resources expected"); },
                (version, descriptor) -> registry.acquire(
                        version.resourceId().equals("test:source_range") ? sourceHandle : destinationHandle),
                UnifiedRenderGraphExecutor::recordBufferTransfer);
        assertArrayEquals(new byte[] { 0, 0, 0, 3, 4, 5, 0, 0 }, destination.bytes);
        scope.close();
        registry.close();
    }

    private static final class TransferBuffer implements BufferResourceAccess {
        private final byte[] bytes;
        private TransferBuffer(byte[] bytes) { this.bytes = bytes; }
        @Override public long size() { return bytes.length; }
        @Override public void write(long offset, java.nio.ByteBuffer data) {
            int length = data.remaining();
            data.get(bytes, Math.toIntExact(offset), length);
        }
        @Override public void copyTo(long sourceOffset, BufferResourceAccess destination,
                long destinationOffset, long length) {
            if (!(destination instanceof TransferBuffer target)) {
                throw new IllegalArgumentException("Incompatible test buffer");
            }
            System.arraycopy(bytes, Math.toIntExact(sourceOffset), target.bytes,
                    Math.toIntExact(destinationOffset), Math.toIntExact(length));
        }
    }

    private static final class TestTexture implements TextureResourceAccess {
        private final Object nativeView = new Object();
        @Override public int width() { return 32; }
        @Override public int height() { return 32; }
        @Override public Object view() { return nativeView; }
    }

    private static final class TestBuffer implements NativeBufferResourceAccess {
        private final Object nativeHandle = new Object();
        @Override public Object nativeBuffer() { return nativeHandle; }
        @Override public long size() { return 256; }
        @Override public void write(long offset, java.nio.ByteBuffer data) {}
        @Override public void copyTo(long sourceOffset, BufferResourceAccess destination,
                long destinationOffset, long length) {}
    }

    private static RenderResourceDescriptor color(String id, RenderResourceDescriptor.Ownership ownership) {
        return new RenderResourceDescriptor(id, RenderResourceDescriptor.Format.RGBA8,
                32, 32, 1, Set.of(RenderResourceDescriptor.Usage.SAMPLED,
                        RenderResourceDescriptor.Usage.COLOR_ATTACHMENT), ownership);
    }

    private static VersionedRenderGraph.Pass textureOutput(String passId, String resourceId, int version) {
        return new VersionedRenderGraph.Pass(passId, List.of(), List.of(
                new VersionedRenderGraph.OutputSlot("color",
                        new VersionedRenderGraph.ResourceVersion(resourceId, version),
                        VersionedRenderGraph.SlotType.anyColor())));
    }

    private static VersionedRenderGraph.Pass textureInput(String passId, String resourceId, int version) {
        return new VersionedRenderGraph.Pass(passId, List.of(
                new VersionedRenderGraph.InputSlot("color",
                        new VersionedRenderGraph.ResourceVersion(resourceId, version),
                        VersionedRenderGraph.SlotType.anyColor())), List.of());
    }
}
