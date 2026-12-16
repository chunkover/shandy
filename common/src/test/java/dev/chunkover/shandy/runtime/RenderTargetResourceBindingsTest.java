package dev.chunkover.shandy.runtime;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.chunkover.shandy.api.RenderResourceDescriptor;
import dev.chunkover.shandy.api.VersionedRenderGraph;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RenderTargetResourceBindingsTest {
    private static RenderResourceDescriptor color() {
        return new RenderResourceDescriptor("minecraft:main_color", RenderResourceDescriptor.Format.RGBA8,
                1280, 720, 1, Set.of(RenderResourceDescriptor.Usage.SAMPLED),
                RenderResourceDescriptor.Ownership.IMPORTED);
    }
    private static RenderResourceDescriptor depth() {
        return new RenderResourceDescriptor("minecraft:main_depth", RenderResourceDescriptor.Format.DEPTH32F,
                1280, 720, 1, Set.of(RenderResourceDescriptor.Usage.DEPTH_ATTACHMENT),
                RenderResourceDescriptor.Ownership.HISTORY);
    }

    @Test void resolvesBorrowedColorAndDepthVersionZeroViews() {
        Object colorView = new Object(), depthView = new Object();
        var snapshot = new RenderTargetSnapshot<>(42, 1280, 720, colorView, Optional.of(depthView));
        try (var bindings = RenderTargetResourceBindings.colorAndDepth(snapshot, "minecraft:main_color", "minecraft:main_depth")) {
            var resolver = bindings.resolver();
            var colorLease = resolver.acquire(new VersionedRenderGraph.ResourceVersion("minecraft:main_color", 0), color());
            var depthLease = resolver.acquire(new VersionedRenderGraph.ResourceVersion("minecraft:main_depth", 0), depth());
            assertSame(colorView, colorLease.value());
            assertSame(depthView, depthLease.value());
            colorLease.close(); depthLease.close();
        }
    }

    @Test void rejectsUnboundResourcesAndProducedVersions() {
        try (var bindings = RenderTargetResourceBindings.colorOnly(
                new RenderTargetSnapshot<>(1, 1280, 720, new Object()), "minecraft:main_color")) {
            var resolver = bindings.resolver();
            assertThrows(IllegalArgumentException.class, () -> resolver.acquire(
                    new VersionedRenderGraph.ResourceVersion("minecraft:other", 0), color()));
            assertThrows(IllegalArgumentException.class, () -> resolver.acquire(
                    new VersionedRenderGraph.ResourceVersion("minecraft:main_color", 1), color()));
        }
    }

    @Test void validatesDescriptorDimensions() {
        try (var bindings = RenderTargetResourceBindings.colorOnly(
                new RenderTargetSnapshot<>(1, 1280, 720, new Object()), "minecraft:main_color")) {
            var wrongSize = new RenderResourceDescriptor("minecraft:main_color", RenderResourceDescriptor.Format.RGBA8,
                    640, 360, 1, Set.of(RenderResourceDescriptor.Usage.SAMPLED), RenderResourceDescriptor.Ownership.IMPORTED);
            assertThrows(IllegalArgumentException.class, () -> bindings.resolver().acquire(
                    new VersionedRenderGraph.ResourceVersion("minecraft:main_color", 0), wrongSize));
        }
    }

    @Test void depthRequiresAnAvailableViewAndRejectsNonHistoryDescriptor() {
        var noDepth = new RenderTargetSnapshot<>(1, 1280, 720, new Object());
        assertThrows(IllegalArgumentException.class, () -> RenderTargetResourceBindings.colorAndDepth(
                noDepth, "minecraft:main_color", "minecraft:main_depth"));
        var snapshot = new RenderTargetSnapshot<>(1, 1280, 720, new Object(), Optional.of(new Object()));
        try (var bindings = RenderTargetResourceBindings.colorAndDepth(snapshot, "minecraft:main_color", "minecraft:main_depth")) {
            var importedDepth = new RenderResourceDescriptor("minecraft:main_depth", RenderResourceDescriptor.Format.DEPTH32F,
                    1280, 720, 1, Set.of(RenderResourceDescriptor.Usage.DEPTH_ATTACHMENT), RenderResourceDescriptor.Ownership.PERSISTENT);
            assertThrows(IllegalArgumentException.class, () -> bindings.resolver().acquire(
                    new VersionedRenderGraph.ResourceVersion("minecraft:main_depth", 0), importedDepth));
        }
    }

    @Test void closedBindingsRejectFurtherResolution() {
        var bindings = RenderTargetResourceBindings.colorOnly(
                new RenderTargetSnapshot<>(1, 1280, 720, new Object()), "minecraft:main_color");
        var resolver = bindings.resolver();
        bindings.close();
        assertThrows(IllegalStateException.class, () -> resolver.acquire(
                new VersionedRenderGraph.ResourceVersion("minecraft:main_color", 0), color()));
    }
}
