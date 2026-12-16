package dev.chunkover.shandy.api;

import java.util.Objects;

/**
 * A single logical render graph composed of typed texture and buffer resource
 * declarations. Passes with the same namespaced ID are one logical pass and
 * may declare both texture and buffer slots.
 */
public record UnifiedRenderGraph(VersionedRenderGraph textures, VersionedBufferGraph buffers) {
    public UnifiedRenderGraph {
        Objects.requireNonNull(textures, "textures");
        Objects.requireNonNull(buffers, "buffers");
    }
}
