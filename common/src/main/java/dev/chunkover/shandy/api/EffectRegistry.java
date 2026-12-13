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
        return register(definition, false);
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
}
