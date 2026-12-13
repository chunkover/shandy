package dev.chunkover.shandy.api;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Registry of executable effect definitions.
 *
 * <p>Definitions are immutable and keyed by namespaced effect ID. The
 * {@code shandy} namespace is reserved for built-in effects. Registration is
 * explicit; merely placing GLSL files in a resource pack does not publish an
 * executable effect.</p>
 */
public final class EffectRegistry {
    private final Map<String, Entry> definitions = new LinkedHashMap<>();
    private final ThreadLocal<List<Registration>> activeProviderRegistrations = new ThreadLocal<>();

    /** Creates an empty registry for isolated tooling and tests. */
    public EffectRegistry() {
    }

    /** Creates a registry preloaded with Shandy's built-in executable effects. */
    public static EffectRegistry createDefault() {
        EffectRegistry registry = new EffectRegistry();
        BuiltinEffectCatalog.definitions().forEach(registry::registerBuiltin);
        return registry;
    }

    /** Registers a community effect. IDs in the reserved {@code shandy} namespace are rejected. */
    public synchronized Registration register(EffectDefinition definition) {
        Registration registration = register(definition, false);
        List<Registration> active = activeProviderRegistrations.get();
        if (active != null) active.add(registration);
        return registration;
    }

    /**
     * Runs a provider synchronously and returns one handle owning every effect
     * it registered. If the provider throws, all registrations made during
     * that invocation are rolled back before the failure is rethrown.
     */
    public RegistrationGroup registerProvider(ShandyEffectProvider provider) {
        Objects.requireNonNull(provider, "provider");
        if (activeProviderRegistrations.get() != null) {
            throw new IllegalStateException("Nested effect provider registration is not supported");
        }
        List<Registration> registrations = new ArrayList<>();
        activeProviderRegistrations.set(registrations);
        try {
            provider.register(this);
            return new RegistrationGroup(registrations);
        } catch (RuntimeException | Error failure) {
            closeRegistrations(registrations, failure);
            throw failure;
        } finally {
            activeProviderRegistrations.remove();
        }
    }

    synchronized Registration registerBuiltin(EffectDefinition definition) {
        return register(definition, true);
    }

    private Registration register(EffectDefinition definition, boolean builtin) {
        Objects.requireNonNull(definition, "definition");
        String namespace = ShaderResourceId.parse(definition.id()).namespace();
        if (!builtin && namespace.equals("shandy")) {
            throw new IllegalArgumentException("The shandy namespace is reserved for built-in effects");
        }
        Entry entry = new Entry(definition, builtin);
        if (definitions.putIfAbsent(definition.id(), entry) != null) {
            throw new IllegalArgumentException("Effect ID is already registered: " + definition.id());
        }
        return new Registration(definition.id(), entry);
    }

    /** Returns the definition for an ID, if registered. */
    public synchronized Optional<EffectDefinition> find(String id) {
        Objects.requireNonNull(id, "id");
        Entry entry = definitions.get(id);
        return entry == null ? Optional.empty() : Optional.of(entry.definition());
    }

    /** Returns a stable snapshot of all registered definitions. */
    public synchronized List<EffectDefinition> definitions() {
        return definitions.values().stream().map(Entry::definition)
                .sorted(Comparator.comparing(EffectDefinition::id)).toList();
    }

    /** Returns the number of registered definitions. */
    public synchronized int size() {
        return definitions.size();
    }

    private synchronized void unregister(String id, Entry expected) {
        definitions.remove(id, expected);
    }

    private static void closeRegistrations(List<Registration> registrations, Throwable primaryFailure) {
        for (int index = registrations.size() - 1; index >= 0; index--) {
            try {
                registrations.get(index).close();
            } catch (RuntimeException | Error closeFailure) {
                primaryFailure.addSuppressed(closeFailure);
            }
        }
    }

    private record Entry(EffectDefinition definition, boolean builtin) {
    }

    /** Handle that removes only the exact registration it created. */
    public final class Registration implements AutoCloseable {
        private final String id;
        private final Entry entry;
        private boolean closed;

        private Registration(String id, Entry entry) {
            this.id = id;
            this.entry = entry;
        }

        @Override
        public void close() {
            synchronized (this) {
                if (closed) return;
                closed = true;
            }
            if (!entry.builtin()) unregister(id, entry);
        }
    }

    /** Owns all registrations produced by one provider invocation. */
    public final class RegistrationGroup implements AutoCloseable {
        private final List<Registration> registrations;
        private boolean closed;

        private RegistrationGroup(List<Registration> registrations) {
            this.registrations = List.copyOf(registrations);
        }

        public int size() {
            return registrations.size();
        }

        @Override
        public void close() {
            synchronized (this) {
                if (closed) return;
                closed = true;
            }
            RuntimeException aggregate = null;
            for (int index = registrations.size() - 1; index >= 0; index--) {
                try {
                    registrations.get(index).close();
                } catch (RuntimeException | Error failure) {
                    if (aggregate == null) {
                        aggregate = new IllegalStateException("Failed to close effect registration group");
                    }
                    aggregate.addSuppressed(failure);
                }
            }
            if (aggregate != null) throw aggregate;
        }
    }
}
