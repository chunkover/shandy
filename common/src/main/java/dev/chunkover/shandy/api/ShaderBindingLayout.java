package dev.chunkover.shandy.api;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable, loader-neutral shader resource binding contract.
 *
 * <p>Binding numbers are unique within a group. The layout describes shader
 * visibility and access intent, not native bind-group objects or GPU handles.</p>
 */
public record ShaderBindingLayout(List<Binding> bindings) {
    public ShaderBindingLayout {
        Objects.requireNonNull(bindings, "bindings");
        if (bindings.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Shader bindings must not contain null");
        }
        List<Binding> ordered = new ArrayList<>(bindings);
        ordered.sort(Comparator.comparingInt(Binding::group).thenComparingInt(Binding::binding));
        Set<String> names = new HashSet<>();
        Set<Long> slots = new HashSet<>();
        for (Binding binding : ordered) {
            if (!names.add(binding.name())) {
                throw new IllegalArgumentException("Duplicate shader binding name: " + binding.name());
            }
            long slot = ((long) binding.group() << 32) | Integer.toUnsignedLong(binding.binding());
            if (!slots.add(slot)) {
                throw new IllegalArgumentException("Duplicate shader binding location: group "
                        + binding.group() + ", binding " + binding.binding());
            }
        }
        bindings = List.copyOf(ordered);
    }

    public static ShaderBindingLayout empty() {
        return new ShaderBindingLayout(List.of());
    }

    public enum Kind {
        UNIFORM_BUFFER,
        STORAGE_BUFFER,
        SAMPLED_TEXTURE,
        STORAGE_TEXTURE,
        SAMPLER
    }

    public enum Access {
        READ_ONLY,
        WRITE_ONLY,
        READ_WRITE,
        NONE
    }

    public record Binding(
            String name,
            int group,
            int binding,
            Kind kind,
            Access access,
            Set<ShaderStage> visibility,
            long minBindingSize,
            Set<RenderResourceDescriptor.Format> textureFormats
    ) {
        public Binding {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(access, "access");
            Objects.requireNonNull(visibility, "visibility");
            Objects.requireNonNull(textureFormats, "textureFormats");
            if (!name.matches("[a-z][a-z0-9_]*")) {
                throw new IllegalArgumentException("Invalid shader binding name: " + name);
            }
            if (group < 0 || binding < 0) {
                throw new IllegalArgumentException("Shader binding group and index must be non-negative");
            }
            visibility = Set.copyOf(visibility);
            textureFormats = Set.copyOf(textureFormats);
            if (visibility.isEmpty()) {
                throw new IllegalArgumentException("Shader binding visibility must not be empty");
            }
            boolean buffer = kind == Kind.UNIFORM_BUFFER || kind == Kind.STORAGE_BUFFER;
            boolean texture = kind == Kind.SAMPLED_TEXTURE || kind == Kind.STORAGE_TEXTURE;
            if (buffer && minBindingSize <= 0) {
                throw new IllegalArgumentException("Buffer bindings require a positive minimum binding size");
            }
            if (!buffer && minBindingSize != 0) {
                throw new IllegalArgumentException("Only buffer bindings may declare a minimum binding size");
            }
            if (texture && textureFormats.isEmpty()) {
                throw new IllegalArgumentException("Texture bindings must declare at least one accepted format");
            }
            if (!texture && !textureFormats.isEmpty()) {
                throw new IllegalArgumentException("Only texture bindings may declare accepted texture formats");
            }
            switch (kind) {
                case UNIFORM_BUFFER, SAMPLED_TEXTURE -> {
                    if (access != Access.READ_ONLY) {
                        throw new IllegalArgumentException(kind + " requires access " + Access.READ_ONLY);
                    }
                }
                case STORAGE_BUFFER, STORAGE_TEXTURE -> {
                    if (access == Access.NONE) {
                        throw new IllegalArgumentException("Storage bindings require an explicit access mode");
                    }
                }
                case SAMPLER -> {
                    if (access != Access.NONE) {
                        throw new IllegalArgumentException(kind + " requires access " + Access.NONE);
                    }
                }
            }
        }

        public static Binding uniformBuffer(String name, int group, int binding,
                long minBindingSize, Set<ShaderStage> visibility) {
            return new Binding(name, group, binding, Kind.UNIFORM_BUFFER, Access.READ_ONLY,
                    visibility, minBindingSize, Set.of());
        }

        public static Binding storageBuffer(String name, int group, int binding,
                long minBindingSize, Access access, Set<ShaderStage> visibility) {
            return new Binding(name, group, binding, Kind.STORAGE_BUFFER, access,
                    visibility, minBindingSize, Set.of());
        }

        public static Binding sampledTexture(String name, int group, int binding,
                Set<RenderResourceDescriptor.Format> formats, Set<ShaderStage> visibility) {
            return new Binding(name, group, binding, Kind.SAMPLED_TEXTURE, Access.READ_ONLY,
                    visibility, 0, formats);
        }

        public static Binding storageTexture(String name, int group, int binding,
                Set<RenderResourceDescriptor.Format> formats, Access access, Set<ShaderStage> visibility) {
            return new Binding(name, group, binding, Kind.STORAGE_TEXTURE, access,
                    visibility, 0, formats);
        }

        public static Binding sampler(String name, int group, int binding, Set<ShaderStage> visibility) {
            return new Binding(name, group, binding, Kind.SAMPLER, Access.NONE,
                    visibility, 0, Set.of());
        }

    }
}
