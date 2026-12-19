package dev.chunkover.shandy.runtime;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;

/** Computes the statically required byte span of SPIR-V buffer block types. */
final class SpirvBufferLayout {
    private static final int OP_TYPE_INT = 21, OP_TYPE_FLOAT = 22, OP_TYPE_VECTOR = 23,
            OP_TYPE_MATRIX = 24, OP_TYPE_ARRAY = 28, OP_TYPE_RUNTIME_ARRAY = 29,
            OP_TYPE_STRUCT = 30, OP_CONSTANT = 43, OP_DECORATE = 71, OP_MEMBER_DECORATE = 72;
    private static final int DECORATION_ARRAY_STRIDE = 6, DECORATION_MATRIX_STRIDE = 7,
            DECORATION_ROW_MAJOR = 4, DECORATION_COL_MAJOR = 5, DECORATION_OFFSET = 35;

    private final Map<Integer, Type> types = new HashMap<>();
    private final Set<Integer> reflectedResultIds = new HashSet<>();
    private final Map<Integer, Long> constants = new HashMap<>();
    private final Map<Integer, Integer> constantTypes = new HashMap<>();
    private final Map<Integer, Integer> integerSignedness = new HashMap<>();
    private final Map<Integer, Long> arrayStrides = new HashMap<>();
    private final Map<Long, MemberLayout> members = new HashMap<>();
    private final Set<Integer> arrayStrideDecorations = new HashSet<>();
    private final Set<Long> offsetDecorations = new HashSet<>();
    private final Set<Long> matrixStrideDecorations = new HashSet<>();
    private final Set<Long> majorOrderDecorations = new HashSet<>();

    private SpirvBufferLayout(ByteBuffer input) {
        ByteBuffer code = input.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        if (code.remaining() < 5 * Integer.BYTES
                || (code.remaining() & (Integer.BYTES - 1)) != 0) {
            throw new IllegalArgumentException(
                    "SPIR-V buffer reflection requires a five-word header and whole 32-bit words");
        }
        int start = code.position(), words = code.remaining() / Integer.BYTES;
        if (code.getInt(start) != 0x07230203) {
            throw new IllegalArgumentException("Invalid SPIR-V module header for buffer reflection");
        }
        int version = code.getInt(start + Integer.BYTES);
        int major = (version >>> 16) & 0xff;
        int minor = (version >>> 8) & 0xff;
        if (major != 1 || minor > 6 || (version & 0xff00_00ff) != 0) {
            throw new IllegalArgumentException("Unsupported or malformed SPIR-V version word");
        }
        int idBound = code.getInt(start + 3 * Integer.BYTES);
        if (idBound <= 0) throw new IllegalArgumentException("SPIR-V id bound must be positive");
        if (code.getInt(start + 4 * Integer.BYTES) != 0) {
            throw new IllegalArgumentException("SPIR-V reserved schema word must be zero");
        }
        for (int cursor = 5; cursor < words;) {
            int header = code.getInt(start + cursor * 4);
            int count = header >>> 16, opcode = header & 0xffff;
            if (count == 0 || count > words - cursor) {
                throw new IllegalArgumentException("Malformed SPIR-V while reflecting buffer layout");
            }
            switch (opcode) {
                case OP_TYPE_INT, OP_TYPE_FLOAT -> {
                    if (count != (opcode == OP_TYPE_INT ? 4 : 3)) throw malformed(opcode);
                    int id = word(code, start, cursor + 1);
                    requireId(id, idBound, "buffer type id");
                    defineResultId(id);
                    int width = word(code, start, cursor + 2);
                    boolean supportedWidth = opcode == OP_TYPE_INT
                            ? width == 8 || width == 16 || width == 32 || width == 64
                            : width == 16 || width == 32 || width == 64;
                    if (!supportedWidth) throw new IllegalArgumentException("Unsupported SPIR-V scalar width");
                    if (opcode == OP_TYPE_INT) {
                        int signedness = word(code, start, cursor + 3);
                        if (signedness != 0 && signedness != 1) {
                            throw new IllegalArgumentException("Invalid SPIR-V integer signedness");
                        }
                        integerSignedness.put(id, signedness);
                    }
                    if (types.putIfAbsent(id, new Type(opcode, width / 8, 0, 0)) != null) {
                        throw new IllegalArgumentException("Duplicate SPIR-V buffer type id " + id);
                    }
                }
                case OP_TYPE_VECTOR, OP_TYPE_MATRIX -> {
                    if (count != 4) throw malformed(opcode);
                    int id = word(code, start, cursor + 1);
                    requireId(id, idBound, "buffer type id");
                    defineResultId(id);
                    int component = word(code, start, cursor + 2);
                    requireId(component, idBound, "component type id");
                    int length = word(code, start, cursor + 3);
                    if (length <= 0) throw new IllegalArgumentException("Invalid SPIR-V vector or matrix length");
                    if (types.putIfAbsent(id, new Type(opcode, 0, component, length)) != null) {
                        throw new IllegalArgumentException("Duplicate SPIR-V buffer type id " + id);
                    }
                }
                case OP_TYPE_ARRAY -> {
                    if (count != 4) throw malformed(opcode);
                    int id = word(code, start, cursor + 1);
                    int elementType = word(code, start, cursor + 2);
                    int lengthId = word(code, start, cursor + 3);
                    requireId(id, idBound, "array type id");
                    defineResultId(id);
                    requireId(elementType, idBound, "array element type id");
                    requireId(lengthId, idBound, "array length constant id");
                    if (types.putIfAbsent(id,
                            new Type(opcode, 0, elementType, lengthId)) != null) {
                        throw new IllegalArgumentException("Duplicate SPIR-V buffer type id " + id);
                    }
                }
                case OP_TYPE_RUNTIME_ARRAY -> {
                    if (count != 3) throw malformed(opcode);
                    int id = word(code, start, cursor + 1);
                    int elementType = word(code, start, cursor + 2);
                    requireId(id, idBound, "runtime array type id");
                    defineResultId(id);
                    requireId(elementType, idBound, "runtime array element type id");
                    if (types.putIfAbsent(id, new Type(opcode, 0, elementType, 0)) != null) {
                        throw new IllegalArgumentException("Duplicate SPIR-V buffer type id " + id);
                    }
                }
                case OP_TYPE_STRUCT -> {
                    if (count < 2) throw malformed(opcode);
                    int id = word(code, start, cursor + 1);
                    requireId(id, idBound, "struct type id");
                    defineResultId(id);
                    int[] fields = new int[count - 2];
                    for (int i = 0; i < fields.length; i++) {
                        fields[i] = word(code, start, cursor + 2 + i);
                        requireId(fields[i], idBound, "struct member type id");
                    }
                    if (types.putIfAbsent(id, new Type(opcode, 0, 0, 0, fields)) != null) {
                        throw new IllegalArgumentException("Duplicate SPIR-V buffer type id " + id);
                    }
                }
                case OP_CONSTANT -> {
                    if (count != 4 && count != 5) throw malformed(opcode);
                    int typeId = word(code, start, cursor + 1);
                    int id = word(code, start, cursor + 2);
                    requireId(typeId, idBound, "constant type id");
                    requireId(id, idBound, "constant result id");
                    defineResultId(id);
                    Type type = types.get(typeId);
                    if (type == null || type.opcode() != OP_TYPE_INT) {
                        throw new IllegalArgumentException("SPIR-V array length constant must have an integer type");
                    }
                    if ((type.size() == 8) != (count == 5)) {
                        throw new IllegalArgumentException("SPIR-V integer constant word count does not match its type width");
                    }
                    long value = Integer.toUnsignedLong(word(code, start, cursor + 3));
                    if (count == 5) value |= Integer.toUnsignedLong(word(code, start, cursor + 4)) << 32;
                    int width = type.size() * Byte.SIZE;
                    int signedness = integerSignedness.getOrDefault(typeId, 0);
                    if (width < Long.SIZE) {
                        long mask = (1L << width) - 1;
                        if ((value & ~mask) != 0) {
                            throw new IllegalArgumentException("SPIR-V integer constant has bits outside its declared width");
                        }
                        value &= mask;
                        if (signedness == 1 && (value & (1L << (width - 1))) != 0) {
                            value |= ~mask;
                        }
                    } else if (signedness == 0 && value < 0) {
                        throw new IllegalArgumentException("Unsigned SPIR-V integer constant exceeds the supported signed 64-bit range");
                    }
                    if (constants.putIfAbsent(id, value) != null) {
                        throw new IllegalArgumentException("Duplicate SPIR-V constant id " + id);
                    }
                    constantTypes.put(id, typeId);
                }
                case OP_DECORATE -> {
                    if (count >= 3 && word(code, start, cursor + 2) == DECORATION_ARRAY_STRIDE) {
                        if (count != 4) throw malformed(opcode);
                        int target = word(code, start, cursor + 1);
                        requireId(target, idBound, "ArrayStride target id");
                        long stride = Integer.toUnsignedLong(word(code, start, cursor + 3));
                        if (stride == 0 || !arrayStrideDecorations.add(target)) {
                            throw new IllegalArgumentException("Invalid or duplicate SPIR-V ArrayStride decoration");
                        }
                        arrayStrides.put(target, stride);
                    }
                }
                case OP_MEMBER_DECORATE -> {
                    if (count < 4) throw malformed(opcode);
                    int structId = word(code, start, cursor + 1);
                    int memberIndex = word(code, start, cursor + 2);
                    requireId(structId, idBound, "member layout struct id");
                    int decoration = word(code, start, cursor + 3);
                    long key = memberKey(structId, memberIndex);
                    MemberLayout current = members.getOrDefault(key, new MemberLayout(-1, -1, false));
                    if (decoration == DECORATION_OFFSET || decoration == DECORATION_MATRIX_STRIDE) {
                        if (count != 5) throw new IllegalArgumentException("SPIR-V buffer layout decoration requires one literal");
                        long value = Integer.toUnsignedLong(word(code, start, cursor + 4));
                        Set<Long> seen = decoration == DECORATION_OFFSET
                                ? offsetDecorations : matrixStrideDecorations;
                        if ((decoration == DECORATION_MATRIX_STRIDE && value == 0) || !seen.add(key)) {
                            throw new IllegalArgumentException("Invalid or duplicate SPIR-V member layout decoration");
                        }
                        current = decoration == DECORATION_OFFSET
                                ? new MemberLayout(value, current.matrixStride(), current.rowMajor())
                                : new MemberLayout(current.offset(), value, current.rowMajor());
                    } else if (decoration == DECORATION_ROW_MAJOR || decoration == DECORATION_COL_MAJOR) {
                        if (count != 4) throw malformed(opcode);
                        if (!majorOrderDecorations.add(key)) {
                            throw new IllegalArgumentException("Duplicate or conflicting SPIR-V matrix major-order decoration");
                        }
                        current = new MemberLayout(current.offset(), current.matrixStride(),
                                decoration == DECORATION_ROW_MAJOR);
                    }
                    members.put(key, current);
                }
                default -> { }
            }
            cursor += count;
        }
        for (Type type : types.values()) {
            if (type.opcode() == OP_TYPE_VECTOR || type.opcode() == OP_TYPE_MATRIX
                    || type.opcode() == OP_TYPE_ARRAY || type.opcode() == OP_TYPE_RUNTIME_ARRAY) {
                Type element = types.get(type.elementType());
                if (element == null) {
                    throw new IllegalArgumentException("SPIR-V buffer type references an undefined element type "
                            + type.elementType());
                }
                if (type.opcode() == OP_TYPE_VECTOR
                        && element.opcode() != OP_TYPE_INT
                        && element.opcode() != OP_TYPE_FLOAT) {
                    throw new IllegalArgumentException("SPIR-V vector components must be scalar integer or floating-point types");
                }
                if (type.opcode() == OP_TYPE_MATRIX) {
                    if (element.opcode() != OP_TYPE_VECTOR) {
                        throw new IllegalArgumentException("SPIR-V matrix columns must be vector types");
                    }
                    Type component = types.get(element.elementType());
                    if (component == null || component.opcode() != OP_TYPE_FLOAT) {
                        throw new IllegalArgumentException("SPIR-V matrix components must be floating-point scalars");
                    }
                }
            }
            if (type.opcode() == OP_TYPE_STRUCT) {
                for (int memberType : type.members()) {
                    if (!types.containsKey(memberType)) {
                        throw new IllegalArgumentException("SPIR-V buffer struct references an undefined member type "
                                + memberType);
                    }
                }
            }
            if (type.opcode() == OP_TYPE_ARRAY && !constants.containsKey(type.length())) {
                throw new IllegalArgumentException("SPIR-V array references an undefined length constant " + type.length());
            }
        }
        for (int constantType : constantTypes.values()) {
            if (!types.containsKey(constantType)) {
                throw new IllegalArgumentException("SPIR-V constant references an undefined integer type");
            }
        }
        for (long key : members.keySet()) {
            int structId = (int) (key >>> 32);
            int memberIndex = (int) key;
            Type struct = types.get(structId);
            if (struct == null || struct.opcode() != OP_TYPE_STRUCT
                    || memberIndex < 0 || memberIndex >= struct.members().length) {
                throw new IllegalArgumentException("SPIR-V member layout decoration targets an invalid struct member");
            }
        }
        for (int target : arrayStrides.keySet()) {
            Type targetType = types.get(target);
            if (targetType == null || (targetType.opcode() != OP_TYPE_ARRAY
                    && targetType.opcode() != OP_TYPE_RUNTIME_ARRAY)) {
                throw new IllegalArgumentException("SPIR-V ArrayStride decoration targets a non-array type");
            }
        }
    }

    static long requiredSize(ByteBuffer input, int structId, boolean allowRuntimeArray) {
        return new SpirvBufferLayout(input).sizeOf(structId, -1, false, 0, allowRuntimeArray, new HashSet<>());
    }

    private long sizeOf(int id, long matrixStride, boolean rowMajor, int depth,
            boolean allowRuntimeArray, Set<Integer> activeTypes) {
        if (depth > 32) throw new IllegalArgumentException("SPIR-V buffer type nesting is too deep");
        if (!activeTypes.add(id)) {
            throw new IllegalArgumentException("SPIR-V buffer type graph contains a recursive value type " + id);
        }
        try {
            Type type = types.get(id);
            if (type == null) throw new IllegalArgumentException("Missing SPIR-V buffer type " + id);
            return switch (type.opcode()) {
            case OP_TYPE_INT, OP_TYPE_FLOAT -> type.size();
            case OP_TYPE_VECTOR -> Math.multiplyExact(sizeOf(type.elementType(), -1, false, depth + 1, false, activeTypes), type.length());
            case OP_TYPE_MATRIX -> {
                if (matrixStride <= 0) throw new IllegalArgumentException("SPIR-V matrix member is missing MatrixStride");
                Type column = types.get(type.elementType());
                if (column == null || column.opcode() != OP_TYPE_VECTOR) {
                    throw new IllegalArgumentException("SPIR-V matrix column type is not a vector");
                }
                Type scalar = types.get(column.elementType());
                if (scalar == null || (scalar.opcode() != OP_TYPE_INT && scalar.opcode() != OP_TYPE_FLOAT)) {
                    throw new IllegalArgumentException("SPIR-V matrix component type must be a scalar");
                }
                long majorCount = rowMajor ? column.length() : type.length();
                long minorCount = rowMajor ? type.length() : column.length();
                long minorSize = Math.multiplyExact((long) scalar.size(), minorCount);
                if (matrixStride < minorSize) {
                    throw new IllegalArgumentException("SPIR-V MatrixStride is smaller than its vector payload");
                }
                yield Math.addExact(Math.multiplyExact(matrixStride, majorCount - 1), minorSize);
            }
            case OP_TYPE_ARRAY -> {
                Long length = constants.get(type.length());
                Long stride = arrayStrides.get(id);
                if (length == null || stride == null || stride <= 0) {
                    throw new IllegalArgumentException("SPIR-V array is missing a constant length or ArrayStride");
                }
                if (length <= 0 || length > Integer.MAX_VALUE) throw new IllegalArgumentException("SPIR-V array length is invalid or too large");
                long elementSize = sizeOf(type.elementType(), matrixStride, rowMajor, depth + 1, false, activeTypes);
                if (stride < elementSize) {
                    throw new IllegalArgumentException("SPIR-V ArrayStride is smaller than its element layout");
                }
                yield Math.multiplyExact(stride, length);
            }
            case OP_TYPE_RUNTIME_ARRAY -> {
                if (!allowRuntimeArray) {
                    throw new IllegalArgumentException("SPIR-V runtime array is only valid as the final member of a storage-buffer block");
                }
                Long stride = arrayStrides.get(id);
                if (stride == null || stride <= 0) {
                    throw new IllegalArgumentException("SPIR-V runtime array is missing a valid ArrayStride");
                }
                long elementSize = sizeOf(type.elementType(), matrixStride, rowMajor, depth + 1, false, activeTypes);
                if (stride < elementSize) {
                    throw new IllegalArgumentException("SPIR-V runtime ArrayStride is smaller than its element layout");
                }
                yield 0L;
            }
            case OP_TYPE_STRUCT -> {
                long end = 0;
                for (int i = 0; i < type.members().length; i++) {
                    MemberLayout layout = members.get(memberKey(id, i));
                    if (layout == null || layout.offset() < 0) {
                        throw new IllegalArgumentException("SPIR-V buffer struct member is missing Offset");
                    }
                    Type memberType = types.get(type.members()[i]);
                    boolean runtimeTail = allowRuntimeArray && i == type.members().length - 1
                            && memberType != null && memberType.opcode() == OP_TYPE_RUNTIME_ARRAY;
                    long memberSize = sizeOf(type.members()[i], layout.matrixStride(),
                            layout.rowMajor(), depth + 1, runtimeTail, activeTypes);
                    end = Math.max(end, Math.addExact(layout.offset(), memberSize));
                }
                yield end;
            }
            default -> throw new IllegalArgumentException("Unsupported SPIR-V buffer type opcode " + type.opcode());
            };
        } finally {
            activeTypes.remove(id);
        }
    }

    private static long memberKey(int structId, int memberIndex) {
        return ((long) structId << 32) | Integer.toUnsignedLong(memberIndex);
    }

    private void defineResultId(int id) {
        if (!reflectedResultIds.add(id)) {
            throw new IllegalArgumentException("Duplicate SPIR-V result id " + id
                    + " among reflected buffer declarations");
        }
    }

    private static void requireId(int id, int bound, String description) {
        if (id <= 0 || id >= bound) {
            throw new IllegalArgumentException("SPIR-V " + description + " exceeds id bound");
        }
    }

    private static int word(ByteBuffer code, int start, int index) {
        return code.getInt(start + index * Integer.BYTES);
    }

    private static IllegalArgumentException malformed(int opcode) {
        return new IllegalArgumentException("Malformed SPIR-V type/layout instruction opcode " + opcode);
    }

    private record Type(int opcode, int size, int elementType, int length, int[] members) {
        Type(int opcode, int size, int elementType, int length) {
            this(opcode, size, elementType, length, new int[0]);
        }
    }

    private record MemberLayout(long offset, long matrixStride, boolean rowMajor) {}
}
