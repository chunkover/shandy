package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderBindingLayout;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Validates SPIR-V descriptor locations against Shandy's declared binding layout.
 *
 * <p>This first validation layer checks that every descriptor-decorated
 * {@code OpVariable} has both DescriptorSet and Binding decorations, that
 * descriptor locations are unique, and that the locations exactly match the
 * declared layout. It also checks the broad SPIR-V storage class for uniform
 * and storage buffers. Image, sampler, access-qualifier, and block-layout
 * reflection are intentionally not inferred here.</p>
 */
public final class SpirvDescriptorBindings {
    private static final int MAGIC = 0x07230203;
    private static final int OP_VARIABLE = 59;
    private static final int OP_DECORATE = 71;
    private static final int DECORATION_BLOCK = 2;
    private static final int DECORATION_BUFFER_BLOCK = 3;
    private static final int DECORATION_BINDING = 33;
    private static final int DECORATION_DESCRIPTOR_SET = 34;
    private static final int STORAGE_UNIFORM_CONSTANT = 0;
    private static final int STORAGE_UNIFORM = 2;
    private static final int STORAGE_STORAGE_BUFFER = 12;

    private SpirvDescriptorBindings() {}

    public static List<Descriptor> inspect(ByteBuffer input) {
        Objects.requireNonNull(input, "input");
        ByteBuffer code = input.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        if (code.remaining() < 20 || (code.remaining() & 3) != 0
                || code.getInt(code.position()) != MAGIC) {
            throw new IllegalArgumentException("Invalid SPIR-V module framing");
        }
        int start = code.position();
        int words = code.remaining() / Integer.BYTES;
        int bound = code.getInt(start + 12);
        if (bound <= 0) throw new IllegalArgumentException("SPIR-V id bound must be positive");

        Map<Integer, Integer> sets = new HashMap<>();
        Map<Integer, Integer> bindings = new HashMap<>();
        Set<Integer> blocks = new HashSet<>();
        Set<Integer> bufferBlocks = new HashSet<>();
        Map<Integer, Variable> variables = new HashMap<>();

        for (int cursor = 5; cursor < words;) {
            int instruction = code.getInt(start + cursor * Integer.BYTES);
            int count = instruction >>> 16;
            int opcode = instruction & 0xffff;
            if (count == 0 || count > words - cursor) {
                throw new IllegalArgumentException("Malformed SPIR-V instruction at word " + cursor);
            }
            if (opcode == OP_DECORATE) {
                if (count < 3) throw new IllegalArgumentException("Malformed OpDecorate");
                int target = word(code, start, cursor + 1);
                int decoration = word(code, start, cursor + 2);
                if (target <= 0 || target >= bound) {
                    throw new IllegalArgumentException("SPIR-V decoration target exceeds id bound");
                }
                if (decoration == DECORATION_DESCRIPTOR_SET || decoration == DECORATION_BINDING) {
                    if (count != 4) throw new IllegalArgumentException("Descriptor decoration requires one literal");
                    Map<Integer, Integer> destination =
                            decoration == DECORATION_DESCRIPTOR_SET ? sets : bindings;
                    if (destination.putIfAbsent(target, word(code, start, cursor + 3)) != null) {
                        throw new IllegalArgumentException("Duplicate descriptor decoration for id " + target);
                    }
                } else if (decoration == DECORATION_BLOCK) {
                    blocks.add(target);
                } else if (decoration == DECORATION_BUFFER_BLOCK) {
                    bufferBlocks.add(target);
                }
            } else if (opcode == OP_VARIABLE) {
                if (count < 4) throw new IllegalArgumentException("Malformed OpVariable");
                int typeId = word(code, start, cursor + 1);
                int resultId = word(code, start, cursor + 2);
                int storageClass = word(code, start, cursor + 3);
                if (resultId <= 0 || resultId >= bound || variables.putIfAbsent(
                        resultId, new Variable(typeId, storageClass)) != null) {
                    throw new IllegalArgumentException("Invalid or duplicate SPIR-V variable id " + resultId);
                }
            }
            cursor += count;
        }

        Set<Integer> decoratedIds = new HashSet<>(sets.keySet());
        decoratedIds.addAll(bindings.keySet());
        List<Descriptor> descriptors = new ArrayList<>();
        Set<Long> locations = new HashSet<>();
        for (int id : decoratedIds) {
            Integer set = sets.get(id);
            Integer binding = bindings.get(id);
            if (set == null || binding == null) {
                throw new IllegalArgumentException(
                        "Descriptor variable " + id + " must declare both DescriptorSet and Binding");
            }
            Variable variable = variables.get(id);
            if (variable == null) {
                throw new IllegalArgumentException("Descriptor decorations target non-variable id " + id);
            }
            if (set < 0 || binding < 0) {
                throw new IllegalArgumentException("Descriptor set and binding must be non-negative");
            }
            long location = ((long) set << 32) | Integer.toUnsignedLong(binding);
            if (!locations.add(location)) {
                throw new IllegalArgumentException("Duplicate SPIR-V descriptor location set="
                        + set + ", binding=" + binding);
            }
            descriptors.add(new Descriptor(id, set, binding, variable.storageClass()));
        }
        descriptors.sort(java.util.Comparator.comparingInt(Descriptor::set)
                .thenComparingInt(Descriptor::binding));
        return List.copyOf(descriptors);
    }

    public static List<Descriptor> validate(ByteBuffer input, ShaderBindingLayout layout) {
        Objects.requireNonNull(layout, "layout");
        List<Descriptor> descriptors = inspect(input);
        Map<Long, Descriptor> actual = new HashMap<>();
        for (Descriptor descriptor : descriptors) {
            actual.put(location(descriptor.set(), descriptor.binding()), descriptor);
        }
        Map<Long, ShaderBindingLayout.Binding> expected = new HashMap<>();
        for (ShaderBindingLayout.Binding binding : layout.bindings()) {
            expected.put(location(binding.group(), binding.binding()), binding);
        }
        for (var entry : actual.entrySet()) {
            ShaderBindingLayout.Binding declaration = expected.get(entry.getKey());
            if (declaration == null) {
                Descriptor descriptor = entry.getValue();
                throw new IllegalArgumentException("SPIR-V declares undeclared descriptor set="
                        + descriptor.set() + ", binding=" + descriptor.binding());
            }
            validateStorageClass(entry.getValue(), declaration);
        }
        for (var entry : expected.entrySet()) {
            if (!actual.containsKey(entry.getKey())) {
                ShaderBindingLayout.Binding binding = entry.getValue();
                throw new IllegalArgumentException("SPIR-V is missing declared descriptor set="
                        + binding.group() + ", binding=" + binding.binding()
                        + " (" + binding.name() + ")");
            }
        }
        return descriptors;
    }

    private static void validateStorageClass(
            Descriptor descriptor, ShaderBindingLayout.Binding binding) {
        int storage = descriptor.storageClass();
        boolean compatible = switch (binding.kind()) {
            case UNIFORM_BUFFER -> storage == STORAGE_UNIFORM;
            case STORAGE_BUFFER -> storage == STORAGE_STORAGE_BUFFER || storage == STORAGE_UNIFORM;
            case SAMPLED_TEXTURE, STORAGE_TEXTURE, SAMPLER -> storage == STORAGE_UNIFORM_CONSTANT;
        };
        if (!compatible) {
            throw new IllegalArgumentException("SPIR-V storage class " + storage
                    + " is incompatible with " + binding.kind() + " at set="
                    + descriptor.set() + ", binding=" + descriptor.binding());
        }
    }

    private static long location(int set, int binding) {
        return ((long) set << 32) | Integer.toUnsignedLong(binding);
    }

    private static int word(ByteBuffer code, int start, int index) {
        return code.getInt(start + index * Integer.BYTES);
    }

    private record Variable(int typeId, int storageClass) {}

    public record Descriptor(int variableId, int set, int binding, int storageClass) {
        public Descriptor {
            if (variableId <= 0 || set < 0 || binding < 0 || storageClass < 0) {
                throw new IllegalArgumentException("Invalid SPIR-V descriptor metadata");
            }
        }
    }
}
