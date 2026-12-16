package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.BufferResourceDescriptor;
import dev.chunkover.shandy.api.RenderResourceDescriptor;
import dev.chunkover.shandy.api.ShaderBindingLayout;
import dev.chunkover.shandy.api.ShaderStage;
import dev.chunkover.shandy.api.UnifiedRenderGraph;
import dev.chunkover.shandy.api.UnifiedRenderGraphCompiler;
import dev.chunkover.shandy.api.VersionedBufferGraph;
import dev.chunkover.shandy.api.VersionedRenderGraph;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ShaderBindingResolverTest {
    private static final Set<ShaderStage> GRAPHICS_STAGES =
            Set.of(ShaderStage.VERTEX, ShaderStage.FRAGMENT);

    @Test
    void resolvesSampledTextureAndUniformBufferSlots() {
        withGraphicsContext(context -> {
            var layout = new ShaderBindingLayout(List.of(
                    ShaderBindingLayout.Binding.sampledTexture("color", 0, 0,
                            Set.of(RenderResourceDescriptor.Format.RGBA8), GRAPHICS_STAGES),
                    ShaderBindingLayout.Binding.uniformBuffer("parameters", 0, 1, 128, GRAPHICS_STAGES)));
            var resolved = ShaderBindingResolver.resolve(layout, context, Map.of());

            assertSame(context.textureInput("color"),
                    resolved.require("color", ShaderBindingResolver.Direction.INPUT).resource());
            assertSame(context.bufferInput("parameters"),
                    resolved.require("parameters", ShaderBindingResolver.Direction.INPUT).resource());
            assertEquals(2, resolved.bindings().size());
        });
    }

    @Test
    void rejectsUniformBindingLargerThanItsGraphBuffer() {
        withGraphicsContext(context -> {
            var layout = new ShaderBindingLayout(List.of(
                    ShaderBindingLayout.Binding.uniformBuffer("parameters", 0, 0, 512, GRAPHICS_STAGES)));
            assertThrows(IllegalArgumentException.class,
                    () -> ShaderBindingResolver.resolve(layout, context, Map.of()));
        });
    }

    @Test
    void resolvesSamplerObjectsSeparatelyFromGraphResources() {
        withGraphicsContext(context -> {
            Object sampler = new Object();
            var layout = new ShaderBindingLayout(List.of(
                    ShaderBindingLayout.Binding.sampler("linear_sampler", 0, 2, GRAPHICS_STAGES)));
            var resolved = ShaderBindingResolver.resolve(layout, context, Map.of("linear_sampler", sampler));
            assertSame(sampler,
                    resolved.require("linear_sampler", ShaderBindingResolver.Direction.SAMPLER).resource());
        });
    }

    @Test
    void rejectsSamplerValuesNotDeclaredByTheLayout() {
        withGraphicsContext(context -> {
            var layout = ShaderBindingLayout.empty();
            assertThrows(IllegalArgumentException.class,
                    () -> ShaderBindingResolver.resolve(layout, context, Map.of("extra", new Object())));
        });
    }

    @Test
    void rejectsComputeVisibilityOnGraphicsPass() {
        withGraphicsContext(context -> {
            var layout = new ShaderBindingLayout(List.of(
                    ShaderBindingLayout.Binding.uniformBuffer("parameters", 0, 0, 64,
                            Set.of(ShaderStage.COMPUTE))));
            assertThrows(IllegalArgumentException.class,
                    () -> ShaderBindingResolver.resolve(layout, context, Map.of()));
        });
    }


    @Test
    void resolvesReadWriteStorageBufferToDistinctSsaVersions() {
        var buffer = new BufferResourceDescriptor("test:storage", 256, 16,
                Set.of(BufferResourceDescriptor.Usage.STORAGE),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var pass = new VersionedBufferGraph.Pass("test:compute",
                VersionedBufferGraph.PassKind.COMPUTE,
                List.of(new VersionedBufferGraph.InputSlot("state",
                        new VersionedBufferGraph.BufferVersion("test:storage", 0),
                        VersionedBufferGraph.ReadAccess.STORAGE)),
                List.of(new VersionedBufferGraph.OutputSlot("state",
                        new VersionedBufferGraph.BufferVersion("test:storage", 1),
                        VersionedBufferGraph.WriteAccess.STORAGE)));
        var graph = UnifiedRenderGraphCompiler.compile(new UnifiedRenderGraph(
                new VersionedRenderGraph(List.of(), List.of()),
                new VersionedBufferGraph(List.of(buffer), List.of(pass))));
        var registry = new ResourceRegistry<Object>();
        BufferResourceAccess storage = new TestBuffer();
        var handle = registry.register("test:storage", ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT, storage, () -> {});
        var scope = UnifiedRenderGraphExecutor.executeScoped(graph, null, null,
                (version, descriptor) -> { throw new AssertionError("No texture resources expected"); },
                (version, descriptor) -> registry.acquire(handle),
                context -> {
                    var layout = new ShaderBindingLayout(List.of(
                            ShaderBindingLayout.Binding.storageBuffer("state", 0, 0, 128,
                                    ShaderBindingLayout.Access.READ_WRITE, Set.of(ShaderStage.COMPUTE))));
                    var resolved = ShaderBindingResolver.resolve(layout, context, Map.of());
                    assertSame(context.bufferInput("state"),
                            resolved.require("state", ShaderBindingResolver.Direction.INPUT).resource());
                    assertSame(context.bufferOutput("state"),
                            resolved.require("state", ShaderBindingResolver.Direction.OUTPUT).resource());
                    assertEquals(2, resolved.bindings().size());
                });
        scope.close();
        registry.close();
    }

    private static void withGraphicsContext(
            java.util.function.Consumer<UnifiedRenderGraphExecutor.PassContext> assertion) {
        var texture = new RenderResourceDescriptor("test:color", RenderResourceDescriptor.Format.RGBA8,
                16, 16, 1, Set.of(RenderResourceDescriptor.Usage.SAMPLED),
                RenderResourceDescriptor.Ownership.IMPORTED);
        var buffer = new BufferResourceDescriptor("test:parameters", 256, 16,
                Set.of(BufferResourceDescriptor.Usage.UNIFORM),
                BufferResourceDescriptor.Lifetime.PERSISTENT);
        var texturePass = new VersionedRenderGraph.Pass("test:draw", List.of(
                new VersionedRenderGraph.InputSlot("color",
                        new VersionedRenderGraph.ResourceVersion("test:color", 0),
                        new VersionedRenderGraph.SlotType(Set.of(RenderResourceDescriptor.Format.RGBA8),
                                16, 16, 1))), List.of());
        var bufferPass = new VersionedBufferGraph.Pass("test:draw",
                VersionedBufferGraph.PassKind.GRAPHICS, List.of(
                new VersionedBufferGraph.InputSlot("parameters",
                        new VersionedBufferGraph.BufferVersion("test:parameters", 0),
                        VersionedBufferGraph.ReadAccess.UNIFORM)), List.of());
        var graph = UnifiedRenderGraphCompiler.compile(new UnifiedRenderGraph(
                new VersionedRenderGraph(List.of(texture), List.of(texturePass)),
                new VersionedBufferGraph(List.of(buffer), List.of(bufferPass))));

        var registry = new ResourceRegistry<Object>();
        Object textureValue = new Object();
        BufferResourceAccess bufferValue = new TestBuffer();
        var textureHandle = registry.register("test:texture", ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT, textureValue, () -> {});
        var bufferHandle = registry.register("test:buffer", ResourceOwner.SHANDY,
                ResourceLifetime.PERSISTENT, bufferValue, () -> {});
        var scope = UnifiedRenderGraphExecutor.executeScoped(graph, null, null,
                (version, descriptor) -> registry.acquire(textureHandle),
                (version, descriptor) -> registry.acquire(bufferHandle),
                context -> assertion.accept(context));
        scope.close();
        registry.close();
    }

    private static final class TestBuffer implements BufferResourceAccess {
        @Override public long size() { return 256; }
        @Override public void write(long offset, ByteBuffer data) {}
        @Override public void copyTo(long sourceOffset, BufferResourceAccess destination,
                long destinationOffset, long length) {}
    }
}
