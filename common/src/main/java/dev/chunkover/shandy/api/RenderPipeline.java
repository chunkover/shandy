package dev.chunkover.shandy.api;

import java.util.List;
import java.util.Objects;

/**
 * Immutable description of an ordered sequence of rendering effects.
 *
 * <p>This is a declarative model, not an executor. A Minecraft platform
 * adapter is responsible for binding sources, allocating targets, and
 * executing the effects.</p>
 */
public record RenderPipeline(
        RenderSource source,
        List<RenderEffect> effects,
        RenderTarget target
) {
    public RenderPipeline {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(effects, "effects");
        Objects.requireNonNull(target, "target");

        effects = List.copyOf(effects);
        if (effects.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Pipeline effects must not contain null");
        }
    }
}
