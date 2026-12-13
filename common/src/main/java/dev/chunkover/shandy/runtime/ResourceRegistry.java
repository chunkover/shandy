package dev.chunkover.shandy.runtime;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Thread-safe registry for opaque resource handles and scoped resource leases.
 *
 * <p>The registry owns only resources marked {@link ResourceOwner#SHANDY}.
 * Imported Minecraft/external resources are borrowed and are never destroyed
 * by this class. All supplied destroyers are dispatched outside the registry
 * monitor through the configured dispatcher. The default constructor invokes
 * them on the calling thread; backend-owned registries configure render-thread
 * dispatch. Off-thread dispatch is asynchronous, so executor implementations
 * are responsible for reporting failures that occur after enqueueing.</p>
 *
 * @param <T> backend-specific resource representation
 */
public final class ResourceRegistry<T> implements AutoCloseable {
    private final UUID registryId = UUID.randomUUID();
    private final Consumer<Runnable> destroyerDispatcher;
    private final ResourceEpoch epoch = new ResourceEpoch();
    private final Map<String, Entry<T>> entries = new HashMap<>();
    private boolean closed;

    /** Creates a registry that invokes destroyers on the calling thread. */
    public ResourceRegistry() {
        this(Runnable::run);
    }

    /**
     * Creates a registry that routes destruction through the supplied dispatcher.
     * The dispatcher should execute inline when already on the owning thread and
     * enqueue otherwise. It must not block waiting for work that requires the
     * current thread, because destroyers are invoked outside the registry lock.
     */
    public ResourceRegistry(Consumer<Runnable> destroyerDispatcher) {
        this.destroyerDispatcher = Objects.requireNonNull(destroyerDispatcher, "destroyerDispatcher");
    }

    /**
     * Registers a resource and returns its opaque handle.
     *
     * @param id unique identifier within this registry
     * @param owner component responsible for destroying the allocation
     * @param lifetime intended lifetime class
     * @param value backend-specific resource value
     * @param destroyer invoked exactly once for a Shandy-owned value, after
     *                  its final lease closes; must be null for borrowed values
     */
    public synchronized ResourceHandle register(
            String id,
            ResourceOwner owner,
            ResourceLifetime lifetime,
            T value,
            Runnable destroyer
    ) {
        ensureOpen();
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(lifetime, "lifetime");
        Objects.requireNonNull(value, "value");

        if (id.isBlank()) {
            throw new IllegalArgumentException("Resource id must not be blank");
        }
        if (owner == ResourceOwner.SHANDY && destroyer == null) {
            throw new IllegalArgumentException("Shandy-owned resources require a destroyer");
        }
        if (owner != ResourceOwner.SHANDY && destroyer != null) {
            throw new IllegalArgumentException("Borrowed resources must not have a destroyer");
        }
        if (entries.containsKey(id)) {
            throw new IllegalArgumentException("Resource id is already registered: " + id);
        }

        ResourceHandle handle = new ResourceHandle(registryId, id, owner, lifetime, epoch.currentToken());
        entries.put(id, new Entry<>(handle, value, destroyer));
        return handle;
    }

    /**
     * Acquires a lease for a current handle.
     *
     * <p>Handle validation and lease-count increment occur under one monitor,
     * so invalidation cannot slip between the validity check and acquisition.</p>
     */
    public synchronized ResourceLease<T> acquire(ResourceHandle handle) {
        ensureOpen();
        Objects.requireNonNull(handle, "handle");
        epoch.requireCurrent(handle.epoch());

        Entry<T> entry = entries.get(handle.id());
        if (entry == null || !entry.handle.equals(handle) || entry.retired) {
            throw new IllegalStateException("Resource handle is not registered: " + handle.id());
        }

        entry.leases++;
        return new ResourceLease<>(entry.value, () -> release(entry));
    }

    /**
     * Unregisters one resource. Existing leases remain valid until closed,
     * while new acquisitions are rejected immediately.
     *
     * @return true when the exact handle was registered and removed
     */
    public boolean unregister(ResourceHandle handle) {
        Objects.requireNonNull(handle, "handle");
        List<Runnable> destroyers = new ArrayList<>(1);
        synchronized (this) {
            ensureOpen();
            Entry<T> entry = entries.get(handle.id());
            if (entry == null || !entry.handle.equals(handle) || entry.retired) {
                return false;
            }
            entries.remove(handle.id());
            entry.retired = true;
            collectDestroyer(entry, destroyers);
        }
        runDestroyers(destroyers);
        return true;
    }

    /**
     * Invalidates all current handles and retires every registered resource.
     * Active leases remain usable until closed; owned values are destroyed
     * after their final lease is released.
     */
    public void invalidate() {
        List<Runnable> destroyers = new ArrayList<>();
        synchronized (this) {
            ensureOpen();
            epoch.invalidate();
            for (Entry<T> entry : entries.values()) {
                entry.retired = true;
                collectDestroyer(entry, destroyers);
            }
            entries.clear();
        }
        runDestroyers(destroyers);
    }

    /**
     * Invalidates all handles and releases resources owned by this registry.
     * Repeated calls are safe.
     */
    @Override
    public void close() {
        List<Runnable> destroyers = new ArrayList<>();
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            epoch.invalidate();
            for (Entry<T> entry : entries.values()) {
                entry.retired = true;
                collectDestroyer(entry, destroyers);
            }
            entries.clear();
        }
        runDestroyers(destroyers);
    }

    public synchronized int registeredCount() {
        return entries.size();
    }

    public synchronized boolean isClosed() {
        return closed;
    }

    private void release(Entry<T> entry) {
        List<Runnable> destroyers = new ArrayList<>(1);
        synchronized (this) {
            if (entry.leases <= 0) {
                throw new IllegalStateException("Resource lease count underflow");
            }
            entry.leases--;
            collectDestroyer(entry, destroyers);
        }
        runDestroyers(destroyers);
    }

    private static <T> void collectDestroyer(Entry<T> entry, List<Runnable> destroyers) {
        if (entry.retired && entry.leases == 0 && !entry.destroyed) {
            entry.destroyed = true;
            if (entry.destroyer != null) {
                destroyers.add(entry.destroyer);
            }
        }
    }

    private void runDestroyers(List<Runnable> destroyers) {
        RuntimeException failure = null;
        for (Runnable destroyer : destroyers) {
            try {
                destroyerDispatcher.accept(destroyer);
            } catch (RuntimeException exception) {
                if (failure == null) {
                    failure = new IllegalStateException("One or more resource destroyers failed");
                }
                failure.addSuppressed(exception);
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Resource registry is closed");
        }
    }

    private static final class Entry<T> {
        private final ResourceHandle handle;
        private final T value;
        private final Runnable destroyer;
        private int leases;
        private boolean retired;
        private boolean destroyed;

        private Entry(ResourceHandle handle, T value, Runnable destroyer) {
            this.handle = handle;
            this.value = value;
            this.destroyer = destroyer;
        }
    }
}
