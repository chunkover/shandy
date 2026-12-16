package dev.chunkover.shandy.fabric;

import dev.chunkover.shandy.Shandy;
import dev.chunkover.shandy.runtime.ShaderSourceReload;
import dev.chunkover.shandy.runtime.ShaderSourceRepository;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Loads Shandy shader assets from the active client resource packs.
 *
 * <p>Resources are read from {@code assets/<namespace>/shaders/shandy/}.
 * Vertex and fragment stages use {@code .vsh} and {@code .fsh}; compute stages use
 * {@code .csh}. Shared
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
            List<ShaderSourceReload.Asset> shaders = new ArrayList<>();
            for (Map.Entry<Identifier, Resource> entry : resourceManager
                    .listResources(ROOT, id -> isShader(id.getPath())).entrySet()) {
                Identifier location = entry.getKey();
                String path = relativePath(location.getPath(), ROOT);
                shaders.add(new ShaderSourceReload.Asset(
                        location.getNamespace(),
                        path,
                        () -> entry.getValue().readAllAsString()
                ));
            }

            List<ShaderSourceReload.Asset> includes = new ArrayList<>();
            for (Map.Entry<Identifier, Resource> entry : resourceManager
                    .listResources(INCLUDE_ROOT, id -> id.getPath().endsWith(".glsl")).entrySet()) {
                Identifier location = entry.getKey();
                String path = relativePath(location.getPath(), INCLUDE_ROOT);
                includes.add(new ShaderSourceReload.Asset(
                        location.getNamespace(),
                        path,
                        () -> entry.getValue().readAllAsString()
                ));
            }

            ShaderSourceReload.Published result = ShaderSourceReload.publish(REPOSITORY, shaders, includes);
            ShaderSourceRepository.Snapshot published = result.snapshot();
            Shandy.LOGGER.log(
                    System.Logger.Level.DEBUG,
                    "Published shader source generation {0}: {1} stages, {2} includes",
                    published.generation(),
                    result.shaderCount(),
                    result.includeCount()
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
            return path.endsWith(".vsh") || path.endsWith(".fsh") || path.endsWith(".csh");
        }

        private static String relativePath(String path, String root) {
            return path.substring(root.length() + 1);
        }
    }
}
