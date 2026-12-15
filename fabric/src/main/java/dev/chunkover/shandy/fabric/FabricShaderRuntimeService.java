package dev.chunkover.shandy.fabric;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import dev.chunkover.shandy.Shandy;
import dev.chunkover.shandy.api.RenderPassProfile;
import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.runtime.PipelineCache;
import dev.chunkover.shandy.runtime.ShaderPipelineRuntime;
import dev.chunkover.shandy.runtime.ShaderProgramRegistry;
import dev.chunkover.shandy.runtime.ShaderProgramRuntimeManager;
import dev.chunkover.shandy.runtime.ShaderProgramRegistrationPool;
import dev.chunkover.shandy.runtime.ShaderSourceRepository;
import net.minecraft.resources.Identifier;

import java.util.Objects;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.Executor;

/**
 * Fabric-owned bridge between resource reloads and per-program Minecraft pipelines.
 *
 * <p>Programs are registered explicitly by a client integration on the render
 * thread. Shandy deliberately does not infer programs from loose shader files:
 * a program identifier, render-pass profile, and compatible shader pair must
 * be supplied by the owner.</p>
 */
public final class FabricShaderRuntimeService implements AutoCloseable {
    private static FabricShaderRuntimeService instance;

    private FabricRenderThreadExecutor renderThread;
    private final ShaderProgramRegistry registry = new ShaderProgramRegistry();
    private final ShaderProgramRuntimeManager<CompiledRenderPipeline> manager =
            new ShaderProgramRuntimeManager<>(registry);
    private final ShaderProgramRegistrationPool registrationPool = new ShaderProgramRegistrationPool();
    private final java.util.function.Consumer<ShaderSourceRepository.Snapshot> reloadListener =
            ignored -> reloadAll();
    private final Map<ShaderResourceId, RenderPassProfile> registeredProfiles = new HashMap<>();
    private final Map<ShaderResourceId, Boolean> registeredParameterized = new HashMap<>();
    private boolean closed;

    private FabricShaderRuntimeService() {
        FabricShaderResources.registerReloadListener(reloadListener);
    }

    /** Installs the singleton service. Called by the Fabric entrypoint. */
    static synchronized void install() {
        if (instance == null) {
            instance = new FabricShaderRuntimeService();
        }
    }

    static void shutdownIfInstalled() {
        FabricShaderRuntimeService current;
        synchronized (FabricShaderRuntimeService.class) {
            current = instance;
        }
        if (current != null) {
            current.close();
        }
    }

    /**
     * Registers an explicitly described shader program.
     *
     * <p>Must be called on Minecraft's render thread. The program's .vsh and
     * .fsh resources must already be available in the repository or a later
     * resource reload will attempt compilation.</p>
     */
    public static void registerProgram(ShaderResourceId id, RenderPassProfile profile, boolean parameterized) {
        FabricShaderRuntimeService service = requireInstance();
        service.register(id, profile, parameterized);
    }

    /**
     * Acquires the latest published pipeline for a registered program.
     * Must be called on the render thread; close the lease after recording/submitting
     * every command that uses its pipeline. Empty means no successful compile yet.
     */
    public static java.util.Optional<PipelineCache.Lease<CompiledRenderPipeline>> tryAcquirePipeline(
            ShaderResourceId id
    ) {
        FabricShaderRuntimeService service = requireInstance();
        service.renderThread().assertRenderThread();
        return service.manager.tryAcquire(id);
    }

    /**
     * Acquires a lease on a shader registration shared by all fullscreen sessions
     * using this loader service. The final lease release unregisters the runtime.
     *
     * <p>Acquisition and release must occur on Minecraft's render thread because
     * retiring a runtime may dispose graphics resources.</p>
     */
    public static AutoCloseable acquireProgram(
            ShaderResourceId id, RenderPassProfile profile, boolean parameterized) {
        FabricShaderRuntimeService service = requireInstance();
        service.renderThread().assertRenderThread();
        service.ensureOpen();
        return service.registrationPool.acquire(id, profile, parameterized, (program, passProfile, hasParameters) -> {
            service.register(program, passProfile, hasParameters);
            return () -> service.unregister(program);
        });
    }

    private void unregister(ShaderResourceId id) {
        renderThread().assertRenderThread();
        manager.unregister(id);
        registeredProfiles.remove(id);
        registeredParameterized.remove(id);
        Shandy.LOGGER.log(System.Logger.Level.INFO, "Unregistered Fabric shader program {0}", id);
    }

    /** Returns the currently registered program identifiers. */
    public static java.util.List<ShaderResourceId> programIds() {
        return requireInstance().manager.programIds();
    }

    private void register(ShaderResourceId id, RenderPassProfile profile, boolean parameterized) {
        ensureOpen();
        renderThread().assertRenderThread();
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(profile, "profile");
        Identifier pipelineId = Identifier.fromNamespaceAndPath(
                id.namespace(), "shandy/" + id.path());
        var subpass = FabricRenderPassLayouts.firstSubpass(profile);
        Executor renderExecutor = task -> renderThread().submit(task);
        ShaderPipelineRuntime<CompiledRenderPipeline> runtime = new ShaderPipelineRuntime<>(
                FabricShaderResources.sourceRepository(),
                renderExecutor,
                task -> renderThread().submit(task),
                program -> MinecraftPipelineCompiler.compile(
                        RenderSystem::getDevice,
                        program,
                        pipelineId,
                        subpass,
                        parameterized,
                        ForkJoinPool.commonPool(),
                        renderExecutor
                )
        );
        RenderPassProfile previousProfile = registeredProfiles.get(id);
        if (previousProfile != null) {
            boolean previousParameterized = registeredParameterized.getOrDefault(id, false);
            if (previousProfile != profile || previousParameterized != parameterized) {
                throw new IllegalArgumentException("Shader program is already registered with incompatible pipeline metadata: " + id);
            }
            return;
        }
        manager.register(id, runtime);
        registeredProfiles.put(id, profile);
        registeredParameterized.put(id, parameterized);
        runtime.reload(id).whenComplete((result, failure) -> {
            if (failure != null) {
                Shandy.LOGGER.log(
                        System.Logger.Level.ERROR,
                        "Fabric initial shader compilation failed for " + id,
                        failure
                );
            } else if (!result.preprocessingSuccessful()) {
                Shandy.LOGGER.log(
                        System.Logger.Level.ERROR,
                        "Fabric shader preprocessing failed for " + id + ": " + result.diagnostics()
                );
            } else {
                Shandy.LOGGER.log(
                        result.published() ? System.Logger.Level.INFO : System.Logger.Level.WARNING,
                        "Fabric initial shader pipeline {0}: {1}",
                        id,
                        result.published() ? "published" : "no pipeline produced"
                );
            }
        });
        Shandy.LOGGER.log(System.Logger.Level.INFO, "Registered Fabric shader program {0}", id);
    }

    private void reloadAll() {
        if (closed || manager.programIds().isEmpty()) {
            return;
        }
        manager.reloadAll().thenAccept(batch -> {
            Shandy.LOGGER.log(
                    System.Logger.Level.INFO,
                    "Fabric shader reload completed: {0} published, {1} failed",
                    batch.publishedCount(),
                    batch.failedCount()
            );
            batch.outcomes().forEach(outcome -> {
                if (outcome.failure().isPresent()) {
                    Shandy.LOGGER.log(
                            System.Logger.Level.ERROR,
                            "Fabric shader reload failed for " + outcome.programId(),
                            outcome.failure().orElseThrow()
                    );
                } else {
                    var result = outcome.result().orElseThrow();
                    if (!result.preprocessingSuccessful()) {
                        Shandy.LOGGER.log(
                                System.Logger.Level.ERROR,
                                "Fabric shader preprocessing failed for {0}: {1}",
                                outcome.programId(),
                                result.diagnostics()
                        );
                    } else if (!result.published()) {
                        Shandy.LOGGER.log(
                                System.Logger.Level.WARNING,
                                "Fabric shader compiler produced no pipeline for {0}",
                                outcome.programId()
                        );
                    }
                }
            });
        }).exceptionally(failure -> {
            Shandy.LOGGER.log(System.Logger.Level.ERROR, "Fabric shader reload batch failed", failure);
            return null;
        });
    }
    private static FabricShaderRuntimeService requireInstance() {
        synchronized (FabricShaderRuntimeService.class) {
            if (instance == null) {
                throw new IllegalStateException("Shandy Fabric shader runtime service is not installed");
            }
            return instance;
        }
    }

    private synchronized FabricRenderThreadExecutor renderThread() {
        if (renderThread == null) {
            renderThread = new FabricRenderThreadExecutor(net.minecraft.client.Minecraft.getInstance());
        }
        return renderThread;
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Fabric shader runtime service is closed");
        }
    }

    @Override
    public void close() {
        if (renderThread != null) {
            renderThread().assertRenderThread();
        }
        if (closed) {
            return;
        }
        closed = true;
        FabricShaderResources.unregisterReloadListener(reloadListener);

        Throwable failure = null;
        try {
            registrationPool.close();
        } catch (RuntimeException | Error closeFailure) {
            failure = closeFailure;
        }
        try {
            manager.close();
        } catch (RuntimeException | Error closeFailure) {
            if (failure == null) failure = closeFailure;
            else if (failure != closeFailure) failure.addSuppressed(closeFailure);
        }
        registeredProfiles.clear();
        registeredParameterized.clear();
        try {
            registry.close();
        } catch (RuntimeException | Error closeFailure) {
            if (failure == null) failure = closeFailure;
            else if (failure != closeFailure) failure.addSuppressed(closeFailure);
        }
        synchronized (FabricShaderRuntimeService.class) {
            if (instance == this) {
                instance = null;
            }
        }
        if (failure instanceof RuntimeException runtimeFailure) throw runtimeFailure;
        if (failure instanceof Error errorFailure) throw errorFailure;
    }
}
