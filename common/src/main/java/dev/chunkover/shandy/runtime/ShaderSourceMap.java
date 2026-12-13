package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable snapshot of shader and include source text.
 *
 * <p>This is a loader-neutral source container. It deliberately performs no
 * resource-pack I/O and owns no native compiler/include allocations. Build a
 * new snapshot after resource reload rather than mutating a snapshot that may
 * already be in use by a compilation.</p>
 */
public final class ShaderSourceMap implements ShaderSource {
    private final Map<ShaderKey, String> shaders;
    private final Map<ShaderResourceId, String> includes;

    private ShaderSourceMap(
            Map<ShaderKey, String> shaders,
            Map<ShaderResourceId, String> includes
    ) {
        this.shaders = Map.copyOf(shaders);
        this.includes = Map.copyOf(includes);
    }

    @Override
    public Optional<String> find(ShaderResourceId id, ShaderStage stage) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(stage, "stage");
        return Optional.ofNullable(shaders.get(new ShaderKey(id, stage)));
    }

    @Override
    public Optional<String> findInclude(ShaderResourceId id) {
        return Optional.ofNullable(includes.get(Objects.requireNonNull(id, "id")));
    }

    public int shaderCount() {
        return shaders.size();
    }

    public int includeCount() {
        return includes.size();
    }

    public static Builder builder() {
        return new Builder();
    }

    private record ShaderKey(ShaderResourceId id, ShaderStage stage) {
        private ShaderKey {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(stage, "stage");
        }
    }

    public static final class Builder {
        private final Map<ShaderKey, String> shaders = new HashMap<>();
        private final Map<ShaderResourceId, String> includes = new HashMap<>();
        private boolean built;

        private Builder() {
        }

        public Builder shader(ShaderResourceId id, ShaderStage stage, String source) {
            ensureMutable();
            ShaderKey key = new ShaderKey(id, stage);
            putUnique(shaders, key, requireSource(source));
            return this;
        }

        public Builder include(ShaderResourceId id, String source) {
            ensureMutable();
            putUnique(includes, Objects.requireNonNull(id, "id"), requireSource(source));
            return this;
        }

        public ShaderSourceMap build() {
            ensureMutable();
            built = true;
            return new ShaderSourceMap(shaders, includes);
        }

        private void ensureMutable() {
            if (built) {
                throw new IllegalStateException("Shader source builder has already been used");
            }
        }

        private static String requireSource(String source) {
            Objects.requireNonNull(source, "source");
            if (source.isBlank()) {
                throw new IllegalArgumentException("Shader source must not be blank");
            }
            return source;
        }

        private static <K> void putUnique(Map<K, String> target, K key, String source) {
            Objects.requireNonNull(key, "key");
            if (target.putIfAbsent(key, source) != null) {
                throw new IllegalArgumentException("Duplicate shader source entry: " + key);
            }
        }
    }
}
