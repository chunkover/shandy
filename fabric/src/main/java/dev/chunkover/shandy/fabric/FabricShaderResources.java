package dev.chunkover.shandy.fabric;

import dev.chunkover.shandy.Shandy;
import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;
import dev.chunkover.shandy.runtime.ShaderSourceMap;
import dev.chunkover.shandy.runtime.ShaderSourceRepository;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;

import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Loads Shandy shader assets from the active client resource packs.
 *
 * <p>Resources are read from {@code assets/<namespace>/shaders/shandy/}.
 * Vertex and fragment stages use {@code .vsh} and {@code .fsh}; shared
 * includes live below {@code include/} and use {@code .glsl}. The effective
 * resource selected by Minecraft's resource manager is used, so pack priority
 * follows vanilla resource-pack rules.</p>
 */
public final class FabricShaderResources {
    private static final String ROOT = "shaders/shandy";
    private static final String INCLUDE_ROOT = ROOT + "/include";
    private static final Identifier LISTENER_ID =
            Identifier.fromNamespaceAndPath(Shandy.MOD_ID, "shader_sources");

    private static final ShaderSourceRepository REPOSITORY = new ShaderSourceRepository();
    private static final CopyOnWriteArrayList<Consumer<ShaderSourceRepository.Snapshot>> RELOAD_LISTENERS =
            new CopyOnWriteArrayList<>();

    private FabricShaderResources() {
    }

    /**
     * Registers a callback invoked synchronously after a new immutable source
     * generation has been published. Callbacks run on Minecraft's resource
     * reload thread and must not perform GPU work directly; schedule that work
     * on the render executor. A failed callback does not roll back publication.
     */
    public static void registerReloadListener(Consumer<ShaderSourceRepository.Snapshot> listener) {
        RELOAD_LISTENERS.add(Objects.requireNonNull(listener, "listener"));
    }

    /** Removes a previously registered source-generation callback. */
    public static void unregisterReloadListener(Consumer<ShaderSourceRepository.Snapshot> listener) {
        RELOAD_LISTENERS.remove(Objects.requireNonNull(listener, "listener"));
    }

    /** Returns the current immutable shader-source snapshot. */
    public static ShaderSourceRepository.Snapshot snapshot() {
        return REPOSITORY.snapshot();
    }

    static ShaderSourceRepository sourceRepository() {
        return REPOSITORY;
    }

    static void install() {
        ResourceLoader.get(PackType.CLIENT_RESOURCES)
                .registerReloadListener(LISTENER_ID, new ReloadListener());
    }

    private static final class ReloadListener implements ResourceManagerReloadListener {
        @Override
        public void onResourceManagerReload(ResourceManager resourceManager) {
            ShaderSourceMap.Builder builder = ShaderSourceMap.builder();
            int shaderCount = 0;
            int includeCount = 0;

            for (Map.Entry<Identifier, Resource> entry : resourceManager
                    .listResources(ROOT, id -> isShader(id.getPath())).entrySet()) {
                Identifier location = entry.getKey();
                String path = relativePath(location.getPath(), ROOT);
                String source = read(location, entry.getValue());

                if (path.endsWith(".vsh")) {
                    builder.shader(id(location, stripExtension(path)), ShaderStage.VERTEX, source);
                    shaderCount++;
                } else if (path.endsWith(".fsh")) {
                    builder.shader(id(location, stripExtension(path)), ShaderStage.FRAGMENT, source);
                    shaderCount++;
                }
            }

            for (Map.Entry<Identifier, Resource> entry : resourceManager
                    .listResources(INCLUDE_ROOT, id -> id.getPath().endsWith(".glsl")).entrySet()) {
                Identifier location = entry.getKey();
                String path = relativePath(location.getPath(), INCLUDE_ROOT);
                builder.include(id(location, stripExtension(path)), read(location, entry.getValue()));
                includeCount++;
            }

            ShaderSourceRepository.Snapshot published = REPOSITORY.publish(builder.build());
            Shandy.LOGGER.log(
                    System.Logger.Level.DEBUG,
                    "Published shader source generation {0}: {1} stages, {2} includes",
                    published.generation(),
                    shaderCount,
                    includeCount
            );
            for (Consumer<ShaderSourceRepository.Snapshot> listener : RELOAD_LISTENERS) {
                try {
                    listener.accept(published);
                } catch (RuntimeException failure) {
                    Shandy.LOGGER.log(
                            System.Logger.Level.ERROR,
                            "shader source reload callback failed for generation " + published.generation(),
                            failure
                    );
                }
            }
        }

        private static boolean isShader(String path) {
            return path.endsWith(".vsh") || path.endsWith(".fsh");
        }

        private static String relativePath(String path, String root) {
            return path.substring(root.length() + 1);
        }

        private static String stripExtension(String path) {
            return path.substring(0, path.lastIndexOf('.'));
        }

        private static ShaderResourceId id(Identifier location, String path) {
            return new ShaderResourceId(location.getNamespace(), path);
        }

        private static String read(Identifier location, Resource resource) {
            try {
                return resource.readAllAsString();
            } catch (IOException exception) {
                throw new IllegalStateException("Failed to read Shandy shader resource " + location, exception);
            }
        }
    }
}
