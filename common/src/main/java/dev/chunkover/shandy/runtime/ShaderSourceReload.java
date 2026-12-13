package dev.chunkover.shandy.runtime;

import java.io.IOException;
import java.util.Objects;

/**
 * Builds and publishes a complete shader-source generation from loader assets.
 *
 * <p>All asset reads and catalog validation finish before the repository is
 * changed. If a read or validation fails, the previously published generation
 * remains active.</p>
 */
public final class ShaderSourceReload {
    private ShaderSourceReload() {
    }

    @FunctionalInterface
    public interface SourceReader {
        String read() throws IOException;
    }

    /** A lazy source asset whose path is relative to its catalog root. */
    public record Asset(String namespace, String relativePath, SourceReader reader) {
        public Asset {
            Objects.requireNonNull(namespace, "namespace");
            Objects.requireNonNull(relativePath, "relativePath");
            Objects.requireNonNull(reader, "reader");
        }
    }

    public record Published(
            ShaderSourceRepository.Snapshot snapshot,
            int shaderCount,
            int includeCount
    ) {
        public Published {
            Objects.requireNonNull(snapshot, "snapshot");
            if (shaderCount < 0 || includeCount < 0) {
                throw new IllegalArgumentException("Resource counts must not be negative");
            }
        }
    }

    /**
     * Reads every supplied asset, validates the complete catalog, and then
     * publishes exactly one new repository generation.
     *
     * @throws IllegalStateException if any asset cannot be read; the original
     *                                IOException is retained as the cause
     * @throws IllegalArgumentException if any asset is invalid or duplicated
     */
    public static Published publish(
            ShaderSourceRepository repository,
            Iterable<Asset> shaders,
            Iterable<Asset> includes
    ) {
        Objects.requireNonNull(repository, "repository");
        Objects.requireNonNull(shaders, "shaders");
        Objects.requireNonNull(includes, "includes");

        ShaderResourceCatalog.Builder builder = ShaderResourceCatalog.builder();
        for (Asset asset : shaders) {
            Objects.requireNonNull(asset, "shader asset");
            builder.addShader(asset.namespace(), asset.relativePath(), read(asset));
        }
        for (Asset asset : includes) {
            Objects.requireNonNull(asset, "include asset");
            builder.addInclude(asset.namespace(), asset.relativePath(), read(asset));
        }

        ShaderResourceCatalog.Result catalog = builder.build();
        ShaderSourceRepository.Snapshot snapshot = repository.publish(catalog.sources());
        return new Published(snapshot, catalog.shaderCount(), catalog.includeCount());
    }

    private static String read(Asset asset) {
        try {
            return Objects.requireNonNull(asset.reader().read(), "asset reader result");
        } catch (IOException failure) {
            throw new IllegalStateException(
                    "Failed to read Shandy shader resource " + asset.namespace() + ":" + asset.relativePath(),
                    failure
            );
        }
    }
}
