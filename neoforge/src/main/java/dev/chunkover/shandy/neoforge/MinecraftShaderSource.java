package dev.chunkover.shandy.neoforge;

import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import dev.chunkover.shandy.runtime.ShaderProgramPreprocessor;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Adapts one fully preprocessed Shandy program to Minecraft's ShaderSource.
 *
 * <p>Shandy includes are expanded before this adapter is created. Native
 * ShaderC include requests are therefore rejected with a cached error result
 * instead of being silently resolved using a different path convention.</p>
 *
 * <p>Cached native include results are owned by this instance and released by
 * {@link #close()}. The caller must keep this source open until all compiler
 * work that can call it has completed.</p>
 */
final class MinecraftShaderSource implements ShaderSource {
    private final Identifier vertexId;
    private final Identifier fragmentId;
    private final Map<ShaderKey, String> shaders;
    private final Map<Identifier, CachedIncludeSource> includeErrors = new HashMap<>();
    private boolean closed;

    MinecraftShaderSource(ShaderProgramPreprocessor.Program program) {
        Objects.requireNonNull(program, "program");
        String base = "shaders/shandy/preprocessed/" + program.id().path();
        this.vertexId = Identifier.fromNamespaceAndPath(
                program.id().namespace(), base + ".vsh");
        this.fragmentId = Identifier.fromNamespaceAndPath(
                program.id().namespace(), base + ".fsh");
        this.shaders = Map.of(
                new ShaderKey(vertexId, ShaderType.VERTEX), program.vertex().source(),
                new ShaderKey(fragmentId, ShaderType.FRAGMENT), program.fragment().source()
        );
    }

    Identifier vertexId() {
        return vertexId;
    }

    Identifier fragmentId() {
        return fragmentId;
    }

    @Override
    public synchronized String getShader(Identifier id, ShaderType type) {
        ensureOpen();
        return shaders.get(new ShaderKey(id, type));
    }

    @Override
    public synchronized CachedIncludeSource getInclude(Identifier id) {
        ensureOpen();
        Objects.requireNonNull(id, "id");
        return includeErrors.computeIfAbsent(id, ignored ->
                CachedIncludeSource.createError(
                        "Unresolved native include '" + id
                                + "': Shandy includes must use namespace:path and be preprocessed first."
                ));
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        includeErrors.values().forEach(CachedIncludeSource::close);
        includeErrors.clear();
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Minecraft shader source is closed");
        }
    }

    private record ShaderKey(Identifier id, ShaderType type) {
        private ShaderKey {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(type, "type");
        }
    }
}
