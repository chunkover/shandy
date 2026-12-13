package dev.chunkover.shandy.api;

/**
 * Entry point for constructing declarative render pipelines.
 */
public final class RenderPipelines {
    private RenderPipelines() {
    }

    public static Builder create() {
        return new Builder();
    }

    public static final class Builder {
        private RenderSource source;
        private RenderTarget target;
        private final java.util.ArrayList<RenderEffect> effects = new java.util.ArrayList<>();

        private Builder() {
        }

        public Builder source(RenderSource source) {
            this.source = java.util.Objects.requireNonNull(source, "source");
            return this;
        }

        public Builder effect(RenderEffect effect) {
            this.effects.add(java.util.Objects.requireNonNull(effect, "effect"));
            return this;
        }

        public Builder output(RenderTarget target) {
            this.target = java.util.Objects.requireNonNull(target, "target");
            return this;
        }

        public RenderPipeline build() {
            if (source == null) {
                throw new IllegalStateException("A render pipeline requires a source");
            }
            if (target == null) {
                throw new IllegalStateException("A render pipeline requires an output target");
            }
            return new RenderPipeline(source, effects, target);
        }
    }
}
