package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.RenderPassProfile;
import dev.chunkover.shandy.api.ShaderResourceId;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Shares one backend program registration between independent effect sessions.
 *
 * <p>Registration callbacks run outside the pool monitor. Concurrent callers
 * join the same in-flight registration instead of registering the program
 * twice. A registration is retired after its final lease is released.</p>
 */
public final class ShaderProgramRegistrationPool implements AutoCloseable {
    private final Map<ShaderResourceId, Entry> entries = new HashMap<>();
    private boolean closed;

    public Lease acquire(ShaderResourceId id, RenderPassProfile profile,
                         boolean parameterized, Registrar registrar) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(registrar, "registrar");

        Entry entry;
        boolean creator = false;
        synchronized (this) {
            ensureOpen();
            entry = entries.get(id);
            if (entry == null) {
                entry = new Entry(profile, parameterized);
                entries.put(id, entry);
                creator = true;
            } else {
                if (entry.profile != profile || entry.parameterized != parameterized) {
                    throw new IllegalArgumentException(
                            "Shader program is already acquired with incompatible metadata: " + id);
                }
                entry.references++;
            }
        }

        if (creator) {
            try {
                AutoCloseable registration = Objects.requireNonNull(
                        registrar.register(id, profile, parameterized),
                        "registrar returned a null registration");
                boolean accepted;
                synchronized (this) {
                    accepted = !closed && entries.get(id) == entry;
                    if (accepted) {
                        entry.registration = registration;
                        entry.references = 1;
                    }
                }
                if (!accepted) {
                    closeQuietly(registration);
                    throw new IllegalStateException("Registration pool closed during acquisition: " + id);
                }
                entry.ready.complete(registration);
            } catch (Throwable failure) {
                synchronized (this) {
                    entries.remove(id, entry);
                }
                entry.ready.completeExceptionally(failure);
                throw propagate(failure);
            }
        } else {
            await(entry.ready);
        }
        return new Lease(id, entry);
    }

    public synchronized int registrationCount() {
        ensureOpen();
        return entries.size();
    }

    @Override
    public void close() {
        Map<ShaderResourceId, Entry> retiring;
        synchronized (this) {
            if (closed) return;
            closed = true;
            retiring = new HashMap<>(entries);
            entries.clear();
        }
        Throwable failure = null;
        for (Entry entry : retiring.values()) {
            AutoCloseable registration = entry.registration;
            if (registration != null && entry.retired.compareAndSet(false, true)) {
                try {
                    registration.close();
                } catch (Exception | Error closeFailure) {
                    failure = accumulate(failure, closeFailure);
                }
            } else if (registration == null) {
                entry.ready.whenComplete((ready, problem) -> {
                    if (ready != null && entry.retired.compareAndSet(false, true)) closeQuietly(ready);
                });
            }
        }
        if (failure instanceof RuntimeException runtimeFailure) throw runtimeFailure;
        if (failure instanceof Error errorFailure) throw errorFailure;
        if (failure != null) throw new IllegalStateException("Failed to close shader registrations", failure);
    }

    private void release(ShaderResourceId id, Entry expected) {
        AutoCloseable retiring = null;
        synchronized (this) {
            if (entries.get(id) != expected) return;
            if (--expected.references < 0) {
                throw new IllegalStateException("Shader registration reference count underflow: " + id);
            }
            if (expected.references == 0) {
                entries.remove(id, expected);
                if (expected.retired.compareAndSet(false, true)) retiring = expected.registration;
            }
        }
        closeRegistration(id, retiring);
    }

    private static void closeRegistration(ShaderResourceId id, AutoCloseable registration) {
        if (registration == null) return;
        try {
            registration.close();
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException("Failed to retire shader registration: " + id, failure);
        }
    }

    private static void closeQuietly(AutoCloseable registration) {
        try { registration.close(); } catch (Exception | Error ignored) { }
    }

    private static AutoCloseable await(CompletableFuture<AutoCloseable> ready) {
        try {
            return ready.join();
        } catch (CompletionException failure) {
            throw propagate(failure.getCause() == null ? failure : failure.getCause());
        }
    }

    private static RuntimeException propagate(Throwable failure) {
        if (failure instanceof RuntimeException runtime) return runtime;
        if (failure instanceof Error error) throw error;
        return new IllegalStateException("Shader registration failed", failure);
    }

    private static Throwable accumulate(Throwable current, Throwable next) {
        if (current == null) return next;
        if (current != next) current.addSuppressed(next);
        return current;
    }

    private synchronized void ensureOpen() {
        if (closed) throw new IllegalStateException("Shader program registration pool is closed");
    }

    @FunctionalInterface
    public interface Registrar {
        AutoCloseable register(ShaderResourceId id, RenderPassProfile profile, boolean parameterized);
    }

    private static final class Entry {
        private final RenderPassProfile profile;
        private final boolean parameterized;
        private final CompletableFuture<AutoCloseable> ready = new CompletableFuture<>();
        private final AtomicBoolean retired = new AtomicBoolean();
        private int references;
        private AutoCloseable registration;

        private Entry(RenderPassProfile profile, boolean parameterized) {
            this.profile = profile;
            this.parameterized = parameterized;
        }
    }

    public final class Lease implements AutoCloseable {
        private final ShaderResourceId id;
        private final Entry entry;
        private final AtomicBoolean released = new AtomicBoolean();

        private Lease(ShaderResourceId id, Entry entry) {
            this.id = id;
            this.entry = entry;
        }

        @Override
        public void close() {
            if (released.compareAndSet(false, true)) release(id, entry);
        }
    }
}
