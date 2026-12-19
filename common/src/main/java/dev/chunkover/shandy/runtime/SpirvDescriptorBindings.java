package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderBindingLayout;
import dev.chunkover.shandy.api.RenderResourceDescriptor;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Reflects descriptor variable types and validates them against Shandy's binding contract. */
public final class SpirvDescriptorBindings {
    private static final int MAGIC = 0x07230203;
    private static final int OP_TYPE_IMAGE = 25;
    private static final int OP_TYPE_SAMPLER = 26;
    private static final int OP_TYPE_SAMPLED_IMAGE = 27;
    private static final int OP_TYPE_STRUCT = 30;
    private static final int OP_TYPE_POINTER = 32;
    private static final int OP_MEMBER_DECORATE = 72;
    private static final int OP_VARIABLE = 59;
    private static final int OP_DECORATE = 71;
    private static final int DECORATION_BLOCK = 2;
    private static final int DECORATION_BUFFER_BLOCK = 3;
    private static final int DECORATION_NON_WRITABLE = 24;
    private static final int DECORATION_NON_READABLE = 25;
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
        SpirvDeclarationIds.validate(code);
        SpirvIdReferences.validate(code);
        if (bound <= 0) throw new IllegalArgumentException("SPIR-V id bound must be positive");

        Map<Integer, Integer> sets = new HashMap<>();
        Map<Integer, Integer> bindings = new HashMap<>();
        Map<Integer, Variable> variables = new HashMap<>();
        Map<Integer, PointerType> pointers = new HashMap<>();
        Map<Integer, ImageType> images = new HashMap<>();
        Set<Integer> samplers = new HashSet<>();
        Set<Integer> sampledImages = new HashSet<>();
        Set<Integer> structures = new HashSet<>();
        Set<Integer> blocks = new HashSet<>();
        Set<Integer> bufferBlocks = new HashSet<>();
        Set<Integer> nonWritable = new HashSet<>();
        Set<Integer> nonReadable = new HashSet<>();
        Map<Integer, int[]> structMembers = new HashMap<>();
        Set<Long> memberNonWritable = new HashSet<>();
        Set<Long> memberNonReadable = new HashSet<>();

        for (int cursor = 5; cursor < words;) {
            int instruction = word(code, start, cursor);
            int count = instruction >>> 16;
            int opcode = instruction & 0xffff;
            if (count == 0 || count > words - cursor) {
                throw new IllegalArgumentException("Malformed SPIR-V instruction at word " + cursor);
            }
            switch (opcode) {
                case OP_DECORATE -> {
                    if (count < 3) throw new IllegalArgumentException("Malformed OpDecorate");
                    int target = word(code, start, cursor + 1);
                    int decoration = word(code, start, cursor + 2);
                    requireId(target, bound, "decoration target");
                    if (decoration == DECORATION_BINDING || decoration == DECORATION_DESCRIPTOR_SET) {
                        if (count != 4) throw new IllegalArgumentException("Descriptor decoration requires one literal");
                        Map<Integer, Integer> destination = decoration == DECORATION_DESCRIPTOR_SET ? sets : bindings;
                        if (destination.putIfAbsent(target, word(code, start, cursor + 3)) != null) {
                            throw new IllegalArgumentException("Duplicate descriptor decoration for id " + target);
                        }
                    } else if (decoration == DECORATION_NON_WRITABLE || decoration == DECORATION_NON_READABLE) {
                        if (count != 3) throw new IllegalArgumentException("Access decoration takes no operands");
                        (decoration == DECORATION_NON_WRITABLE ? nonWritable : nonReadable).add(target);
                    } else if (decoration == DECORATION_BLOCK || decoration == DECORATION_BUFFER_BLOCK) {
                        if (count != 3) throw new IllegalArgumentException("Block decoration takes no operands");
                        (decoration == DECORATION_BLOCK ? blocks : bufferBlocks).add(target);
                    }
                }
                case OP_TYPE_IMAGE -> {
                    if (count != 9 && count != 10) throw new IllegalArgumentException("Malformed OpTypeImage");
                    int resultId = word(code, start, cursor + 1);
                    requireId(resultId, bound, "image type id");
                    int sampled = word(code, start, cursor + 7);
                    if (sampled != 1 && sampled != 2 && sampled != 0) {
                        throw new IllegalArgumentException("Invalid OpTypeImage Sampled operand");
                    }
                    if (images.putIfAbsent(resultId, new ImageType(sampled, word(code, start, cursor + 8))) != null) {
                        throw new IllegalArgumentException("Duplicate SPIR-V type id " + resultId);
                    }
                }
                case OP_TYPE_SAMPLER -> {
                    if (count != 2) throw new IllegalArgumentException("Malformed OpTypeSampler");
                    int id = word(code, start, cursor + 1);
                    requireId(id, bound, "sampler type id");
                    if (!samplers.add(id)) throw new IllegalArgumentException("Duplicate SPIR-V type id " + id);
                }
                case OP_TYPE_SAMPLED_IMAGE -> {
                    if (count != 3) throw new IllegalArgumentException("Malformed OpTypeSampledImage");
                    int id = word(code, start, cursor + 1);
                    requireId(id, bound, "sampled image type id");
                    if (!sampledImages.add(id)) throw new IllegalArgumentException("Duplicate SPIR-V type id " + id);
                }
                case OP_TYPE_STRUCT -> {
                    if (count < 2) throw new IllegalArgumentException("Malformed OpTypeStruct");
                    int id = word(code, start, cursor + 1);
                    requireId(id, bound, "struct type id");
                    if (!structures.add(id)) throw new IllegalArgumentException("Duplicate SPIR-V type id " + id);
                    int[] memberTypes = new int[count - 2];
                    for (int i = 0; i < memberTypes.length; i++) {
                        memberTypes[i] = word(code, start, cursor + 2 + i);
                        requireId(memberTypes[i], bound, "struct member type id");
                    }
                    structMembers.put(id, memberTypes);
                }
                case OP_MEMBER_DECORATE -> {
                    if (count < 4) throw new IllegalArgumentException("Malformed OpMemberDecorate");
                    int structId = word(code, start, cursor + 1);
                    int memberIndex = word(code, start, cursor + 2);
                    int decoration = word(code, start, cursor + 3);
                    requireId(structId, bound, "member decoration struct id");
                    if (decoration == DECORATION_NON_WRITABLE || decoration == DECORATION_NON_READABLE) {
                        if (count != 4) throw new IllegalArgumentException("Member access decoration takes no operands");
                        long key = memberKey(structId, memberIndex);
                        Set<Long> target = decoration == DECORATION_NON_WRITABLE
                                ? memberNonWritable : memberNonReadable;
                        if (!target.add(key)) throw new IllegalArgumentException("Duplicate SPIR-V member access decoration");
                    }
                }
                case OP_TYPE_POINTER -> {
                    if (count != 4) throw new IllegalArgumentException("Malformed OpTypePointer");
                    int id = word(code, start, cursor + 1);
                    int storage = word(code, start, cursor + 2);
                    int pointee = word(code, start, cursor + 3);
                    requireId(id, bound, "pointer type id");
                    requireId(pointee, bound, "pointer pointee id");
                    if (pointers.putIfAbsent(id, new PointerType(storage, pointee)) != null) {
                        throw new IllegalArgumentException("Duplicate SPIR-V type id " + id);
                    }
                }
                case OP_VARIABLE -> {
                    if (count < 4) throw new IllegalArgumentException("Malformed OpVariable");
                    int typeId = word(code, start, cursor + 1);
                    int resultId = word(code, start, cursor + 2);
                    int storageClass = word(code, start, cursor + 3);
                    requireId(typeId, bound, "variable type id");
                    requireId(resultId, bound, "variable result id");
                    if (variables.putIfAbsent(resultId, new Variable(typeId, storageClass)) != null) {
                        throw new IllegalArgumentException("Duplicate SPIR-V variable id " + resultId);
                    }
                }
                default -> { }
            }
            cursor += count;
        }

        Set<Long> contradictoryMembers = new HashSet<>(memberNonWritable);
        contradictoryMembers.retainAll(memberNonReadable);
        if (!contradictoryMembers.isEmpty()) {
            throw new IllegalArgumentException("SPIR-V struct member cannot be both NonWritable and NonReadable");
        }
        Set<Long> decoratedMembers = new HashSet<>(memberNonWritable);
        decoratedMembers.addAll(memberNonReadable);
        for (long key : decoratedMembers) {
            int structId = (int) (key >>> 32);
            int memberIndex = (int) key;
            int[] memberTypes = structMembers.get(structId);
            if (memberTypes == null || memberIndex < 0 || memberIndex >= memberTypes.length) {
                throw new IllegalArgumentException("SPIR-V member access decoration targets an invalid struct member");
            }
        }
        Set<Integer> decoratedIds = new HashSet<>(sets.keySet());
        decoratedIds.addAll(bindings.keySet());
        List<Descriptor> descriptors = new ArrayList<>();
        Set<Long> locations = new HashSet<>();
        for (int id : decoratedIds) {
            Integer set = sets.get(id);
            Integer binding = bindings.get(id);
            if (set == null || binding == null) {
                throw new IllegalArgumentException("Descriptor variable " + id
                        + " must declare both DescriptorSet and Binding");
            }
            Variable variable = variables.get(id);
            if (variable == null) throw new IllegalArgumentException("Descriptor decorations target non-variable id " + id);
            if (set < 0 || binding < 0) throw new IllegalArgumentException("Descriptor set and binding must be non-negative");
            PointerType pointer = pointers.get(variable.typeId());
            if (pointer == null) throw new IllegalArgumentException("Descriptor variable " + id + " does not use an OpTypePointer");
            if (pointer.storageClass() != variable.storageClass()) {
                throw new IllegalArgumentException("Descriptor variable and pointer storage classes differ for id " + id);
            }
            int pointee = pointer.pointeeType();
            DescriptorKind kind;
            if (variable.storageClass() == STORAGE_UNIFORM_CONSTANT) {
                if (images.containsKey(pointee)) {
                    ImageType image = images.get(pointee);
                    kind = image.sampled() == 2 ? DescriptorKind.STORAGE_IMAGE
                            : image.sampled() == 1 ? DescriptorKind.SAMPLED_IMAGE : DescriptorKind.UNKNOWN_IMAGE;
                } else if (samplers.contains(pointee)) {
                    kind = DescriptorKind.SAMPLER;
                } else if (sampledImages.contains(pointee)) {
                    kind = DescriptorKind.COMBINED_IMAGE_SAMPLER;
                } else {
                    throw new IllegalArgumentException("Unsupported UniformConstant descriptor pointee type " + pointee);
                }
            } else if (variable.storageClass() == STORAGE_UNIFORM) {
                if (!structures.contains(pointee) || !blocks.contains(pointee)) {
                    throw new IllegalArgumentException("Uniform buffer descriptor must point to a Block-decorated struct");
                }
                kind = bufferBlocks.contains(pointee) ? DescriptorKind.LEGACY_STORAGE_BUFFER : DescriptorKind.UNIFORM_BUFFER;
            } else if (variable.storageClass() == STORAGE_STORAGE_BUFFER) {
                if (!structures.contains(pointee) || !blocks.contains(pointee)) {
                    throw new IllegalArgumentException("Storage buffer descriptor must point to a Block-decorated struct");
                }
                kind = DescriptorKind.STORAGE_BUFFER;
            } else {
                throw new IllegalArgumentException("Unsupported descriptor storage class " + variable.storageClass());
            }
            long location = location(set, binding);
            if (!locations.add(location)) throw new IllegalArgumentException("Duplicate SPIR-V descriptor location set="
                    + set + ", binding=" + binding);
            if (nonWritable.contains(id) && nonReadable.contains(id)) {
                throw new IllegalArgumentException("Descriptor variable cannot be both NonWritable and NonReadable");
            }
            boolean reflectedNonWritable = nonWritable.contains(id);
            boolean reflectedNonReadable = nonReadable.contains(id);
            if (kind == DescriptorKind.STORAGE_BUFFER || kind == DescriptorKind.LEGACY_STORAGE_BUFFER) {
                AccessSummary summary = summarizeAccess(pointee, structMembers, memberNonWritable,
                        memberNonReadable, 0);
                reflectedNonWritable |= !summary.writable();
                reflectedNonReadable |= !summary.readable();
            }
            if (reflectedNonWritable && reflectedNonReadable) {
                throw new IllegalArgumentException("Descriptor cannot be both effectively NonWritable and NonReadable");
            }
            int imageFormat = images.containsKey(pointee) ? images.get(pointee).format() : -1;
            long bufferSize = kind == DescriptorKind.UNIFORM_BUFFER
                    || kind == DescriptorKind.STORAGE_BUFFER || kind == DescriptorKind.LEGACY_STORAGE_BUFFER
                    ? SpirvBufferLayout.requiredSize(input, pointee,
                            kind == DescriptorKind.STORAGE_BUFFER || kind == DescriptorKind.LEGACY_STORAGE_BUFFER) : -1;
            descriptors.add(new Descriptor(id, set, binding, variable.storageClass(), kind,
                    imageFormat, reflectedNonWritable, reflectedNonReadable, bufferSize));
        }
        descriptors.sort(Comparator.comparingInt(Descriptor::set).thenComparingInt(Descriptor::binding));
        return List.copyOf(descriptors);
    }

    public static List<Descriptor> validate(ByteBuffer input, ShaderBindingLayout layout) {
        Objects.requireNonNull(layout, "layout");
        List<Descriptor> descriptors = inspect(input);
        Map<Long, Descriptor> actual = new HashMap<>();
        for (Descriptor descriptor : descriptors) actual.put(location(descriptor.set(), descriptor.binding()), descriptor);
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
            validateKind(entry.getValue(), declaration);
            if (entry.getValue().bufferSize() >= 0
                    && entry.getValue().bufferSize() > declaration.minBindingSize()) {
                throw new IllegalArgumentException("SPIR-V buffer requires " + entry.getValue().bufferSize()
                        + " bytes but binding " + declaration.name() + " declares minBindingSize "
                        + declaration.minBindingSize());
            }
        }
        for (var entry : expected.entrySet()) {
            if (!actual.containsKey(entry.getKey())) {
                ShaderBindingLayout.Binding binding = entry.getValue();
                throw new IllegalArgumentException("SPIR-V is missing declared descriptor set="
                        + binding.group() + ", binding=" + binding.binding() + " (" + binding.name() + ")");
            }
        }
        return descriptors;
    }

    private static void validateKind(Descriptor descriptor, ShaderBindingLayout.Binding binding) {
        boolean compatible = switch (binding.kind()) {
            case UNIFORM_BUFFER -> descriptor.kind() == DescriptorKind.UNIFORM_BUFFER;
            case STORAGE_BUFFER -> descriptor.kind() == DescriptorKind.STORAGE_BUFFER
                    || descriptor.kind() == DescriptorKind.LEGACY_STORAGE_BUFFER;
            case SAMPLED_TEXTURE -> descriptor.kind() == DescriptorKind.SAMPLED_IMAGE;
            case STORAGE_TEXTURE -> descriptor.kind() == DescriptorKind.STORAGE_IMAGE;
            case SAMPLER -> descriptor.kind() == DescriptorKind.SAMPLER;
        };
        if (!compatible) throw new IllegalArgumentException("SPIR-V descriptor type " + descriptor.kind()
                + " is incompatible with " + binding.kind() + " at set=" + descriptor.set()
                + ", binding=" + descriptor.binding());

        if (descriptor.kind() == DescriptorKind.STORAGE_IMAGE) {
            if (descriptor.imageFormat() == 0) {
                throw new IllegalArgumentException("Storage images with Unknown format require formatless storage-image support");
            }
            RenderResourceDescriptor.Format reflected = switch (descriptor.imageFormat()) {
                case 2 -> RenderResourceDescriptor.Format.RGBA16F;
                case 4 -> RenderResourceDescriptor.Format.RGBA8;
                default -> null;
            };
            if (reflected == null || !binding.textureFormats().contains(reflected)) {
                throw new IllegalArgumentException("SPIR-V storage image format " + descriptor.imageFormat()
                        + " is not accepted by binding " + binding.name());
            }
        }
        if (descriptor.kind() == DescriptorKind.STORAGE_IMAGE
                || descriptor.kind() == DescriptorKind.STORAGE_BUFFER
                || descriptor.kind() == DescriptorKind.LEGACY_STORAGE_BUFFER) {
            boolean readOnly = descriptor.nonWritable();
            boolean writeOnly = descriptor.nonReadable();
            if (binding.access() == ShaderBindingLayout.Access.READ_ONLY && !readOnly) {
                throw new IllegalArgumentException("Storage binding " + binding.name() + " must be NonWritable");
            }
            if (binding.access() == ShaderBindingLayout.Access.WRITE_ONLY && !writeOnly) {
                throw new IllegalArgumentException("Storage binding " + binding.name() + " must be NonReadable");
            }
            if (binding.access() == ShaderBindingLayout.Access.READ_WRITE && (readOnly || writeOnly)) {
                throw new IllegalArgumentException("Read-write storage binding " + binding.name()
                        + " cannot carry a one-way access decoration");
            }
        }
    }


    private static AccessSummary summarizeAccess(int typeId, Map<Integer, int[]> structures,
            Set<Long> nonWritable, Set<Long> nonReadable, int depth) {
        if (depth > 32) throw new IllegalArgumentException("SPIR-V access layout nesting is too deep");
        int[] members = structures.get(typeId);
        if (members == null) return new AccessSummary(true, true);
        if (members.length == 0) return new AccessSummary(true, true);
        boolean readable = false;
        boolean writable = false;
        for (int i = 0; i < members.length; i++) {
            long key = memberKey(typeId, i);
            if (nonWritable.contains(key) && nonReadable.contains(key)) {
                throw new IllegalArgumentException("SPIR-V struct member cannot be both NonWritable and NonReadable");
            }
            AccessSummary child = summarizeAccess(members[i], structures, nonWritable, nonReadable, depth + 1);
            readable |= child.readable() && !nonReadable.contains(key);
            writable |= child.writable() && !nonWritable.contains(key);
        }
        return new AccessSummary(readable, writable);
    }

    private static long memberKey(int structId, int memberIndex) {
        return ((long) structId << 32) | Integer.toUnsignedLong(memberIndex);
    }

    private static void requireId(int id, int bound, String description) {
        if (id <= 0 || id >= bound) throw new IllegalArgumentException("SPIR-V " + description + " exceeds id bound");
    }

    private static long location(int set, int binding) {
        return ((long) set << 32) | Integer.toUnsignedLong(binding);
    }

    private static int word(ByteBuffer code, int start, int index) {
        return code.getInt(start + index * Integer.BYTES);
    }

    private record AccessSummary(boolean readable, boolean writable) {}
    private record Variable(int typeId, int storageClass) {}
    private record PointerType(int storageClass, int pointeeType) {}
    private record ImageType(int sampled, int format) {}

    public enum DescriptorKind {
        UNIFORM_BUFFER, STORAGE_BUFFER, LEGACY_STORAGE_BUFFER,
        SAMPLED_IMAGE, STORAGE_IMAGE, UNKNOWN_IMAGE, SAMPLER, COMBINED_IMAGE_SAMPLER
    }

    public record Descriptor(int variableId, int set, int binding, int storageClass, DescriptorKind kind,
            int imageFormat, boolean nonWritable, boolean nonReadable, long bufferSize) {
        public Descriptor {
            if (variableId <= 0 || set < 0 || binding < 0 || storageClass < 0) {
                throw new IllegalArgumentException("Invalid SPIR-V descriptor metadata");
            }
            Objects.requireNonNull(kind, "kind");
            if (bufferSize < -1) throw new IllegalArgumentException("Invalid reflected buffer size");
        }
    }
}
