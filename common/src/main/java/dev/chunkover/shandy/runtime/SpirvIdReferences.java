package dev.chunkover.shandy.runtime;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Validates references for the core SPIR-V instruction families whose ID
 * operand positions are currently modeled here.
 *
 * <p>This is intentionally a partial grammar-driven check, not a complete
 * SPIR-V grammar interpreter. Instructions and operand forms not listed below
 * are left untouched. Definitions are collected before references are checked,
 * so legal forward references in the modeled declarations are supported.</p>
 */
final class SpirvIdReferences {
    private static final int MAGIC = 0x07230203;

    private SpirvIdReferences() {}

    static void validate(ByteBuffer input) {
        ByteBuffer code = input.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        int start = code.position();
        if (code.remaining() < 20 || (code.remaining() & 3) != 0
                || code.getInt(start) != MAGIC) {
            throw new IllegalArgumentException("Invalid SPIR-V module framing");
        }

        int words = code.remaining() / Integer.BYTES;
        int bound = code.getInt(start + 3 * Integer.BYTES);
        if (bound <= 0) throw new IllegalArgumentException("SPIR-V id bound must be positive");

        // Reuse the complete core result-id table and its duplicate/bound checks.
        SpirvDeclarationIds.validate(code);

        Set<Integer> definitions = new HashSet<>();
        List<Integer> references = new ArrayList<>();
        Map<Integer, Integer> forwardPointerStorageClasses = new HashMap<>();
        Map<Integer, Integer> pointerStorageClasses = new HashMap<>();
        Map<Integer, Integer> resultTypes = new HashMap<>();
        Map<Integer, Integer> integerWidths = new HashMap<>();
        for (int cursor = 5; cursor < words;) {
            int header = word(code, start, cursor);
            int count = header >>> 16;
            int opcode = header & 0xffff;
            if (count == 0 || count > words - cursor) {
                throw new IllegalArgumentException("Malformed SPIR-V instruction at word " + cursor);
            }

            int resultIndex = SpirvDeclarationIds.resultWordIndex(opcode);
            if (resultIndex != 0) {
                requireOperands(count, resultIndex + 1, opcode);
                int resultId = word(code, start, cursor + resultIndex);
                addId(definitions, resultId, bound, "result", opcode);
                if (resultIndex == 2) {
                    requireOperands(count, 3, opcode);
                    resultTypes.put(resultId, word(code, start, cursor + 1));
                }
                if (opcode == 21) {
                    requireOperands(count, 4, opcode);
                    int width = word(code, start, cursor + 2);
                    if (width <= 0) {
                        throw new IllegalArgumentException("SPIR-V integer type width must be positive");
                    }
                    integerWidths.put(resultId, width);
                }
            }
            collectReferences(code, start, cursor, count, opcode, references, bound);
            collectForwardPointerMetadata(code, start, cursor, count, opcode,
                    forwardPointerStorageClasses, pointerStorageClasses);
            cursor += count;
        }

        validateForwardPointers(forwardPointerStorageClasses, pointerStorageClasses);

        // OpSwitch case literals consume one or more words according to the
        // integer width of the selector's result type.
        for (int cursor = 5; cursor < words;) {
            int header = word(code, start, cursor);
            int count = header >>> 16;
            int opcode = header & 0xffff;
            if (opcode == 251) {
                collectSwitchReferences(code, start, cursor, count,
                        resultTypes, integerWidths, references, bound);
            }
            cursor += count;
        }

        for (int id : references) {
            if (!definitions.contains(id)) {
                throw new IllegalArgumentException("Undefined SPIR-V ID reference " + id);
            }
        }
    }

    private static void collectReferences(ByteBuffer code, int start, int cursor, int count,
            int opcode, List<Integer> references, int bound) {
        if (SpirvOperandGrammar.collectReferences(
                code, start, cursor, count, opcode, bound, references)) {
            return;
        }
        switch (opcode) {
            case 23, 24, 25, 27, 29 -> reference(code, start, cursor, count, 2,
                    opcode, references, bound);
            case 28 -> {
                reference(code, start, cursor, count, 2, opcode, references, bound);
                reference(code, start, cursor, count, 3, opcode, references, bound);
            }
            case 30, 33 -> {
                for (int index = 2; index < count; index++) {
                    reference(code, start, cursor, count, index, opcode, references, bound);
                }
            }
            case 32 -> reference(code, start, cursor, count, 3, opcode, references, bound);
            case 39 -> reference(code, start, cursor, count, 1, opcode, references, bound);
            case 1, 41, 42, 43, 44, 45, 46, 48, 49, 50 ->
                reference(code, start, cursor, count, 1, opcode, references, bound);
            case 12 -> {
                reference(code, start, cursor, count, 1, opcode, references, bound);
                reference(code, start, cursor, count, 3, opcode, references, bound);
                for (int index = 5; index < count; index++) {
                    reference(code, start, cursor, count, index, opcode, references, bound);
                }
            }
            case 54 -> {
                reference(code, start, cursor, count, 1, opcode, references, bound);
                reference(code, start, cursor, count, 4, opcode, references, bound);
            }
            case 55 -> reference(code, start, cursor, count, 1, opcode, references, bound);
            case 57 -> {
                reference(code, start, cursor, count, 1, opcode, references, bound);
                reference(code, start, cursor, count, 3, opcode, references, bound);
                for (int index = 4; index < count; index++) {
                    reference(code, start, cursor, count, index, opcode, references, bound);
                }
            }
            case 59 -> {
                reference(code, start, cursor, count, 1, opcode, references, bound);
                if (count > 4) reference(code, start, cursor, count, 4, opcode, references, bound);
            }
            case 61 -> {
                reference(code, start, cursor, count, 1, opcode, references, bound);
                reference(code, start, cursor, count, 3, opcode, references, bound);
            }
            case 62 -> {
                reference(code, start, cursor, count, 1, opcode, references, bound);
                reference(code, start, cursor, count, 2, opcode, references, bound);
            }
            case 65, 66, 67, 70 -> {
                reference(code, start, cursor, count, 1, opcode, references, bound);
                reference(code, start, cursor, count, 3, opcode, references, bound);
                for (int index = 4; index < count; index++) {
                    reference(code, start, cursor, count, index, opcode, references, bound);
                }
            }
            case 15 -> collectEntryPointReferences(code, start, cursor, count, references, bound);
            case 331 -> {
                reference(code, start, cursor, count, 1, opcode, references, bound);
                for (int index = 3; index < count; index++) {
                    reference(code, start, cursor, count, index, opcode, references, bound);
                }
            }
            case 71, 72 -> reference(code, start, cursor, count, 1,
                    opcode, references, bound);
            case 74 -> {
                reference(code, start, cursor, count, 1, opcode, references, bound);
                for (int index = 2; index < count; index++) {
                    reference(code, start, cursor, count, index, opcode, references, bound);
                }
            }
            case 75 -> {
                if (count < 4 || ((count - 2) & 1) != 0) {
                    throw new IllegalArgumentException("Malformed SPIR-V OpGroupMemberDecorate pairs");
                }
                reference(code, start, cursor, count, 1, opcode, references, bound);
                for (int index = 2; index < count; index += 2) {
                    reference(code, start, cursor, count, index, opcode, references, bound);
                }
            }
            case 245 -> {
                if (count < 5 || ((count - 3) & 1) != 0) {
                    throw new IllegalArgumentException("Malformed SPIR-V OpPhi operand pairs");
                }
                reference(code, start, cursor, count, 1, opcode, references, bound);
                for (int index = 3; index < count; index++) {
                    reference(code, start, cursor, count, index, opcode, references, bound);
                }
            }
            case 249 -> reference(code, start, cursor, count, 1, opcode, references, bound);
            case 250 -> {
                for (int index = 1; index <= 3; index++) {
                    reference(code, start, cursor, count, index, opcode, references, bound);
                }
            }
            default -> {
                // Operand positions for this opcode are not modeled yet.
            }
        }
    }

    private static void collectSwitchReferences(ByteBuffer code, int start, int cursor,
            int count, Map<Integer, Integer> resultTypes, Map<Integer, Integer> integerWidths,
            List<Integer> references, int bound) {
        requireOperands(count, 3, 251);
        int selectorId = word(code, start, cursor + 1);
        int defaultLabelId = word(code, start, cursor + 2);
        addId(references, selectorId, bound, "selector", 251);
        addId(references, defaultLabelId, bound, "default label", 251);

        Integer selectorType = resultTypes.get(selectorId);
        Integer bitWidth = selectorType == null ? null : integerWidths.get(selectorType);
        if (bitWidth == null || bitWidth <= 0) {
            throw new IllegalArgumentException(
                    "SPIR-V OpSwitch selector must have a known integer result type");
        }
        int literalWordCount = (int) (((long) bitWidth + Integer.SIZE - 1) / Integer.SIZE);
        int pairWordCount = literalWordCount + 1;
        int caseWords = count - 3;
        if (caseWords % pairWordCount != 0) {
            throw new IllegalArgumentException("Malformed SPIR-V OpSwitch case literal/label pairs");
        }
        for (int index = 3; index < count; index += pairWordCount) {
            addId(references, word(code, start, cursor + index + literalWordCount),
                    bound, "case label", 251);
        }
    }

    private static void collectForwardPointerMetadata(ByteBuffer code, int start, int cursor,
            int count, int opcode, Map<Integer, Integer> forwardPointers,
            Map<Integer, Integer> pointerTypes) {
        if (opcode == 39) {
            requireOperands(count, 3, opcode);
            int pointerId = word(code, start, cursor + 1);
            int storageClass = word(code, start, cursor + 2);
            if (forwardPointers.putIfAbsent(pointerId, storageClass) != null) {
                throw new IllegalArgumentException("Duplicate SPIR-V OpTypeForwardPointer for id "
                        + pointerId);
            }
        } else if (opcode == 32) {
            requireOperands(count, 4, opcode);
            int pointerId = word(code, start, cursor + 1);
            int storageClass = word(code, start, cursor + 2);
            pointerTypes.put(pointerId, storageClass);
        }
    }

    private static void validateForwardPointers(Map<Integer, Integer> forwardPointers,
            Map<Integer, Integer> pointerTypes) {
        for (Map.Entry<Integer, Integer> declaration : forwardPointers.entrySet()) {
            Integer actualStorageClass = pointerTypes.get(declaration.getKey());
            if (actualStorageClass == null) {
                throw new IllegalArgumentException("SPIR-V forward pointer id "
                        + declaration.getKey() + " has no OpTypePointer definition");
            }
            if (!actualStorageClass.equals(declaration.getValue())) {
                throw new IllegalArgumentException("SPIR-V forward pointer storage class mismatch for id "
                        + declaration.getKey());
            }
        }
    }

    private static void collectEntryPointReferences(ByteBuffer code, int start, int cursor,
            int count, List<Integer> references, int bound) {
        if (count < 4) throw new IllegalArgumentException("Malformed SPIR-V OpEntryPoint");
        reference(code, start, cursor, count, 2, 15, references, bound);

        // The name is a null-terminated byte string packed into 32-bit words.
        int stringWord = 3;
        boolean terminated = false;
        while (stringWord < count && !terminated) {
            int packed = word(code, start, cursor + stringWord);
            for (int byteIndex = 0; byteIndex < Integer.BYTES; byteIndex++) {
                int value = (packed >>> (byteIndex * Byte.SIZE)) & 0xff;
                if (value == 0) {
                    int paddingMask = -1 << ((byteIndex + 1) * Byte.SIZE);
                    if (byteIndex < Integer.BYTES - 1 && (packed & paddingMask) != 0) {
                        throw new IllegalArgumentException("Non-zero padding in SPIR-V OpEntryPoint name");
                    }
                    terminated = true;
                    break;
                }
            }
            stringWord++;
        }
        if (!terminated) throw new IllegalArgumentException("Unterminated SPIR-V OpEntryPoint name");

        // Interface IDs may legally be forward references.
        for (int index = stringWord; index < count; index++) {
            reference(code, start, cursor, count, index, 15, references, bound);
        }
    }

    private static void reference(ByteBuffer code, int start, int cursor, int count,
            int index, int opcode, List<Integer> references, int bound) {
        requireOperands(count, index + 1, opcode);
        addId(references, word(code, start, cursor + index), bound, "reference", opcode);
    }

    private static void addId(Set<Integer> ignored, int id, int bound, String role, int opcode) {
        if (id <= 0 || id >= bound) {
            throw new IllegalArgumentException("SPIR-V " + role + " for opcode " + opcode
                    + " exceeds id bound");
        }
        ignored.add(id);
    }

    private static void addId(List<Integer> ids, int id, int bound, String role, int opcode) {
        if (id <= 0 || id >= bound) {
            throw new IllegalArgumentException("SPIR-V " + role + " for opcode " + opcode
                    + " exceeds id bound");
        }
        ids.add(id);
    }

    private static void requireOperands(int count, int required, int opcode) {
        if (count < required) {
            throw new IllegalArgumentException("Malformed SPIR-V instruction opcode " + opcode);
        }
    }

    private static int word(ByteBuffer code, int start, int index) {
        return code.getInt(start + index * Integer.BYTES);
    }
}
