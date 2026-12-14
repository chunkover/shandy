package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.RenderPassProfile;
import dev.chunkover.shandy.api.ShaderResourceId;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Shares one backend program registration between independent effect sessions.
 *
 * <p>The first acquisition invokes the registrar. Further acquisitions of the
 * same program and compatible metadata share that registration. The underlying
 * registration is closed only after the final lease is released.</p>
 *
 * <p>All registrar and close callbacks execute outside the pool monitor. The
 * pool serializes acquisition/release transitions so a program cannot be
 * concurrently registered twice or retired while a new owner is joining.</p>
 */
public final class ShaderProgramRegistrationPool implements AutoCloseable {
    private final Map<ShaderResourceId, Entry> entries = new HashMap<>();
    private boolean closed;

    /**
     * Acquires a shared registration.
     *
     * @throws IllegalArgumentException if the identifier is already held with
     *                                  incompatible render metadata
     */
    public synchronized Lease acquire(
            ShaderResourceId id,
            RenderPassProfile profile,
            boolean parameterized,
            Registrar registrar
    ) {
        ensureOpen();
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(registrar, "registrar");

        Entry existing = entries.get(id);
        if (existing != null) {
            if (existing.profile != profile || existing.parameterized != parameterized) {
                throw new IllegalArgumentException(
                        "Shader program is already acquired with incompatible metadata: " + id);
            }
            existing.references++;
            return new Lease(id, existing);
        }

        AutoCloseable registration = Objects.requireNonNull(
                registrar.register(id, profile, parameterized),
                "registrar returned a null registration");
        Entry created = new Entry(profile, parameterized, registration);
        created.references = 1;
        entries.put(id, created);
        return new Lease(id, created);
    }

    /** Returns the number of currently shared program registrations. */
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
            try {
                entry.registration.close();
            } catch (Exception | Error closeFailure) {
                if (failure == null) failure = closeFailure;
                else if (failure != closeFailure) failure.addSuppressed(closeFailure);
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
                retiring = expected.registration;
            }
        }
        if (retiring != null) {
            try {
                retiring.close();
            } catch (RuntimeException | Error failure) {
                throw failure;
            } catch (Exception failure) {
                throw new IllegalStateException("Failed to retire shader registration: " + id, failure);
            }
        }
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("Shader program registration pool is closed");
    }

    @FunctionalInterface
    public interface Registrar {
        AutoCloseable register(ShaderResourceId id, RenderPassProfile profile, boolean parameterized);
    }

    private static final class Entry {
        private final RenderPassProfile profile;
        private final boolean parameterized;
        private final AutoCloseable registration;
        private int references;

        private Entry(RenderPassProfile profile, boolean parameterized, AutoCloseable registration) {
            this.profile = profile;
            this.parameterized = parameterized;
            this.registration = registration;
        }
    }

    /** Idempotent ownership handle for one reference to a shared registration. */
    public final class Lease implements AutoCloseable {
        private final ShaderResourceId id;
        private final Entry entry;
        private boolean released;

        private Lease(ShaderResourceId id, Entry entry) {
            this.id = id;
            this.entry = entry;
        }

        @Override
        public void close() {
            synchronized (this) {
                if (released) return;
                released = true;
            }
            release(id, entry);
        }
    }
}
