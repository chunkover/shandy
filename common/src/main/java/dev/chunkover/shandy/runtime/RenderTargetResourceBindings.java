package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.RenderResourceDescriptor;
import dev.chunkover.shandy.api.VersionedRenderGraph;
import java.util.Objects;
import java.util.Optional;

/** Binds callback-scoped Minecraft main-target views to version-zero graph resources. */
public final class RenderTargetResourceBindings<T> implements AutoCloseable {
    private final RenderTargetSnapshot<T> snapshot;
    private final String colorResourceId;
    private final Optional<String> depthResourceId;
    private boolean closed;

    public RenderTargetResourceBindings(RenderTargetSnapshot<T> snapshot, String colorResourceId,
                                        Optional<String> depthResourceId) {
        this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
        this.colorResourceId = requireResourceId(colorResourceId, "colorResourceId");
        this.depthResourceId = Objects.requireNonNull(depthResourceId, "depthResourceId")
                .map(id -> requireResourceId(id, "depthResourceId"));
        if (this.depthResourceId.isPresent() && snapshot.depthView().isEmpty())
            throw new IllegalArgumentException("A depth resource was requested but the frame has no usable depth view");
        if (this.depthResourceId.filter(this.colorResourceId::equals).isPresent())
            throw new IllegalArgumentException("Color and depth resources must have different IDs");
    }

    public static <T> RenderTargetResourceBindings<T> colorOnly(RenderTargetSnapshot<T> snapshot, String colorResourceId) {
        return new RenderTargetResourceBindings<>(snapshot, colorResourceId, Optional.empty());
    }

    public static <T> RenderTargetResourceBindings<T> colorAndDepth(
            RenderTargetSnapshot<T> snapshot, String colorResourceId, String depthResourceId) {
        return new RenderTargetResourceBindings<>(snapshot, colorResourceId, Optional.of(depthResourceId));
    }

    /** Returns a resolver for graph version-zero inputs; leases never close Minecraft-owned views. */
    public RenderGraphExecutor.ResourceResolver<T> resolver() {
        ensureOpen();
        return (version, descriptor) -> {
            ensureOpen();
            Objects.requireNonNull(version, "version");
            Objects.requireNonNull(descriptor, "descriptor");
            if (version.version() != 0)
                throw new IllegalArgumentException("Minecraft frame targets only bind graph version zero: " + version);
            if (version.resourceId().equals(colorResourceId)) {
                validateColorDescriptor(descriptor);
                return new ResourceLease<>(snapshot.colorView(), () -> {});
            }
            if (depthResourceId.filter(version.resourceId()::equals).isPresent()) {
                validateDepthDescriptor(descriptor);
                return new ResourceLease<>(snapshot.depthView().orElseThrow(), () -> {});
            }
            throw new IllegalArgumentException("No Minecraft main-target binding for " + version);
        };
    }

    private void validateColorDescriptor(RenderResourceDescriptor d) {
        if (d.ownership() != RenderResourceDescriptor.Ownership.IMPORTED
                || (d.format() != RenderResourceDescriptor.Format.RGBA8 && d.format() != RenderResourceDescriptor.Format.RGBA16F)
                || !d.usages().contains(RenderResourceDescriptor.Usage.SAMPLED)
                || d.width() != snapshot.width() || d.height() != snapshot.height() || d.samples() != 1)
            throw new IllegalArgumentException("Main color binding requires a matching single-sample, sampleable IMPORTED color descriptor");
    }

    private void validateDepthDescriptor(RenderResourceDescriptor d) {
        if (d.ownership() != RenderResourceDescriptor.Ownership.HISTORY
                || d.format() != RenderResourceDescriptor.Format.DEPTH32F
                || !d.usages().contains(RenderResourceDescriptor.Usage.DEPTH_ATTACHMENT)
                || d.width() != snapshot.width() || d.height() != snapshot.height() || d.samples() != 1)
            throw new IllegalArgumentException("Main depth binding requires a matching single-sample DEPTH32F HISTORY attachment descriptor");
    }

    private static String requireResourceId(String id, String name) {
        Objects.requireNonNull(id, name);
        if (!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))
            throw new IllegalArgumentException(name + " must be namespaced: " + id);
        return id;
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("Main-target resource bindings are closed");
    }

    /** Invalidates this resolver without closing borrowed Minecraft views. */
    @Override public void close() { closed = true; }
}
