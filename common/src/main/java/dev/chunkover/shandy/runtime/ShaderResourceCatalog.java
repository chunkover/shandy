package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;

import java.util.Objects;

/**
 * Converts loader-relative Shandy asset paths into one immutable source map.
 *
 * <p>Adapters pass paths relative to {@code shaders/shandy/}. Program stages
 * are stored at paths such as {@code post/example.vsh}, {@code post/example.fsh},
 * or {@code compute/example.csh}; shared includes are
 * relative to {@code include/}, such as {@code common/color.glsl}. This keeps
 * path interpretation identical across Fabric and NeoForge.</p>
 */
public final class ShaderResourceCatalog {
    private ShaderResourceCatalog() {
    }

    public static Builder builder() {
        return new Builder();
    }

    public record Result(ShaderSourceMap sources, int shaderCount, int includeCount) {
        public Result {
            Objects.requireNonNull(sources, "sources");
            if (shaderCount < 0 || includeCount < 0) {
                throw new IllegalArgumentException("Resource counts must not be negative");
            }
        }
    }

    public static final class Builder {
        private final ShaderSourceMap.Builder sources = ShaderSourceMap.builder();
        private int shaderCount;
        private int includeCount;
        private boolean built;

        private Builder() {
        }

        /** Adds a .vsh, .fsh, or .csh path relative to shaders/shandy/. */
        public Builder addShader(String namespace, String relativePath, String source) {
            ensureMutable();
            Objects.requireNonNull(namespace, "namespace");
            Objects.requireNonNull(relativePath, "relativePath");
            Objects.requireNonNull(source, "source");

            ShaderStage stage;
            if (relativePath.endsWith(".vsh")) {
                stage = ShaderStage.VERTEX;
            } else if (relativePath.endsWith(".fsh")) {
                stage = ShaderStage.FRAGMENT;
            } else if (relativePath.endsWith(".csh")) {
                stage = ShaderStage.COMPUTE;
            } else {
                throw new IllegalArgumentException("Unsupported Shandy shader stage path: " + relativePath);
            }
            String programPath = stripExtension(relativePath);
            sources.shader(new ShaderResourceId(namespace, programPath), stage, source);
            shaderCount++;
            return this;
        }

        /** Adds a .glsl path relative to shaders/shandy/include/. */
        public Builder addInclude(String namespace, String relativePath, String source) {
            ensureMutable();
            Objects.requireNonNull(namespace, "namespace");
            Objects.requireNonNull(relativePath, "relativePath");
            Objects.requireNonNull(source, "source");
            if (!relativePath.endsWith(".glsl")) {
                throw new IllegalArgumentException("Unsupported Shandy include path: " + relativePath);
            }
            sources.include(new ShaderResourceId(namespace, stripExtension(relativePath)), source);
            includeCount++;
            return this;
        }

        public Result build() {
            ensureMutable();
            built = true;
            return new Result(sources.build(), shaderCount, includeCount);
        }

        private void ensureMutable() {
            if (built) {
                throw new IllegalStateException("Shader resource catalog builder has already been used");
            }
        }

        private static String stripExtension(String path) {
            return path.substring(0, path.lastIndexOf('.'));
        }
    }
}
