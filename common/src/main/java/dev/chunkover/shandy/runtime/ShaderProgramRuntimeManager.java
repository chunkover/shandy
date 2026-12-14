package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * Owns the per-program pipeline runtimes for one loader/backend instance.
 *
 * <p>This class is intentionally backend-agnostic. The loader creates each
 * {@link ShaderPipelineRuntime} with its concrete Minecraft compiler and
 * render-thread dispatchers, then transfers ownership to this manager.
 * Closing the manager closes registrations and runtimes; callers must invoke
 * close on the graphics thread required by those runtimes.</p>
 */
public final class ShaderProgramRuntimeManager<T extends AutoCloseable> implements AutoCloseable {
    private final ShaderProgramRegistry registry;
    private final Map<ShaderResourceId, ManagedRuntime<T>> runtimes = new LinkedHashMap<>();
    private boolean closed;

    public ShaderProgramRuntimeManager(ShaderProgramRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    /**
     * Takes ownership of a runtime and registers it for resource reloads.
     *
     * @throws IllegalArgumentException if a runtime is already registered for the identifier
     */
    public synchronized void register(ShaderResourceId id, ShaderPipelineRuntime<T> runtime) {
        ensureOpen();
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(runtime, "runtime");
        if (runtimes.containsKey(id)) {
            throw new IllegalArgumentException("Shader runtime is already registered: " + id);
        }

        ShaderProgramRegistry.Registration registration = registry.register(id, runtime::reload);
        runtimes.put(id, new ManagedRuntime<>(runtime, registration));
    }

    /**
     * Unregisters and retires one managed runtime. Outstanding pipeline leases
     * remain valid until released; the runtime cache defers native disposal
     * according to its configured graphics-thread dispatcher.
     *
     * @return true when a runtime was found and retired, false when absent
     */
    public boolean unregister(ShaderResourceId id) {
        Objects.requireNonNull(id, "id");
        ManagedRuntime<T> retiring;
        synchronized (this) {
            ensureOpen();
            retiring = runtimes.remove(id);
        }
        if (retiring == null) {
            return false;
        }

        Throwable failure = null;
        try {
            retiring.registration().close();
        } catch (RuntimeException | Error closeFailure) {
            failure = closeFailure;
        }
        try {
            retiring.runtime().close();
        } catch (RuntimeException | Error closeFailure) {
            if (failure == null) failure = closeFailure;
            else if (failure != closeFailure) failure.addSuppressed(closeFailure);
        }
        if (failure instanceof RuntimeException runtimeFailure) throw runtimeFailure;
        if (failure instanceof Error errorFailure) throw errorFailure;
        return true;
    }

    /** Returns the identifiers currently owned by this manager. */
    public synchronized java.util.List<ShaderResourceId> programIds() {
        ensureOpen();
        return runtimes.keySet().stream().sorted(
                java.util.Comparator.comparing(ShaderResourceId::toString)).toList();
    }

    /**
     * Acquires the latest published pipeline for a registered program.
     *
     * @return empty when the program is registered but has not compiled successfully yet
     * @throws IllegalArgumentException when no runtime is registered for the identifier
     */
    public synchronized java.util.Optional<PipelineCache.Lease<T>> tryAcquire(ShaderResourceId id) {
        ensureOpen();
        Objects.requireNonNull(id, "id");
        ManagedRuntime<T> managed = runtimes.get(id);
        if (managed == null) {
            throw new IllegalArgumentException("No shader runtime is registered: " + id);
        }
        return managed.runtime().tryAcquire();
    }

    /** Requests a reload of every managed runtime. */
    public CompletableFuture<ShaderProgramRegistry.ReloadBatch> reloadAll() {
        synchronized (this) {
            ensureOpen();
        }
        return registry.reloadAll();
    }

    /**
     * Releases all registrations and runtimes. Every runtime is attempted even
     * if an earlier close operation fails; later failures are suppressed.
     */
    @Override
    public void close() {
        Map<ShaderResourceId, ManagedRuntime<T>> retiring;
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            retiring = new LinkedHashMap<>(runtimes);
            runtimes.clear();
        }

        Throwable failure = null;
        for (ManagedRuntime<T> managed : retiring.values()) {
            try {
                managed.registration().close();
            } catch (RuntimeException | Error closeFailure) {
                failure = accumulate(failure, closeFailure);
            }
            try {
                managed.runtime().close();
            } catch (RuntimeException | Error closeFailure) {
                failure = accumulate(failure, closeFailure);
            }
        }

        if (failure instanceof RuntimeException runtimeFailure) {
            throw runtimeFailure;
        }
        if (failure instanceof Error errorFailure) {
            throw errorFailure;
        }
    }

    private static Throwable accumulate(Throwable current, Throwable next) {
        if (current == null) {
            return next;
        }
        if (current != next) {
            current.addSuppressed(next);
        }
        return current;
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Shader program runtime manager is closed");
        }
    }

    private record ManagedRuntime<T extends AutoCloseable>(
            ShaderPipelineRuntime<T> runtime,
            ShaderProgramRegistry.Registration registration
    ) {
    }
}
