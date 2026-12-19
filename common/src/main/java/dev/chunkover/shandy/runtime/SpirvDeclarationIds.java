package dev.chunkover.shandy.runtime;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashSet;
import java.util.Set;

/**
 * Checks result-id uniqueness for the SPIR-V declaration classes currently
 * consumed by Shandy's reflection layer.
 *
 * <p>This is intentionally not a complete SPIR-V grammar validator. It covers
 * type declarations, constant declarations, and variables; executable
 * instructions and extension instruction sets require their own grammar.</p>
 */
final class SpirvDeclarationIds {
    private static final int FIRST_TYPE_OPCODE = 19;
    private static final int LAST_TYPE_OPCODE = 38;
    private static final int FIRST_CONSTANT_OPCODE = 41;
    private static final int LAST_CONSTANT_OPCODE = 46;
    private static final int FIRST_SPEC_CONSTANT_OPCODE = 48;
    private static final int LAST_SPEC_CONSTANT_OPCODE = 52;
    private static final int OP_VARIABLE = 59;

    private SpirvDeclarationIds() {}

    static void validate(ByteBuffer input) {
        ByteBuffer code = input.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        int start = code.position();
        int words = code.remaining() / Integer.BYTES;
        int bound = code.getInt(start + 3 * Integer.BYTES);
        Set<Integer> resultIds = new HashSet<>();

        for (int cursor = 5; cursor < words;) {
            int header = code.getInt(start + cursor * Integer.BYTES);
            int wordCount = header >>> 16;
            int opcode = header & 0xffff;
            if (wordCount == 0 || wordCount > words - cursor) {
                throw new IllegalArgumentException(
                        "Malformed SPIR-V instruction at word " + cursor);
            }

            if (opcode >= FIRST_TYPE_OPCODE && opcode <= LAST_TYPE_OPCODE) {
                if (wordCount < 2) {
                    throw new IllegalArgumentException("Malformed SPIR-V type declaration opcode " + opcode);
                }
                define(code.getInt(start + (cursor + 1) * Integer.BYTES),
                        bound, resultIds, "type declaration");
            } else if (isConstantOpcode(opcode)) {
                if (wordCount < 3) {
                    throw new IllegalArgumentException("Malformed SPIR-V constant declaration opcode " + opcode);
                }
                define(code.getInt(start + (cursor + 2) * Integer.BYTES),
                        bound, resultIds, "constant declaration");
            } else if (opcode == OP_VARIABLE) {
                if (wordCount < 4) {
                    throw new IllegalArgumentException("Malformed OpVariable declaration");
                }
                define(code.getInt(start + (cursor + 2) * Integer.BYTES),
                        bound, resultIds, "variable declaration");
            }
            cursor += wordCount;
        }
    }

    private static boolean isConstantOpcode(int opcode) {
        return (opcode >= FIRST_CONSTANT_OPCODE && opcode <= LAST_CONSTANT_OPCODE)
                || (opcode >= FIRST_SPEC_CONSTANT_OPCODE && opcode <= LAST_SPEC_CONSTANT_OPCODE);
    }

    private static void define(int id, int bound, Set<Integer> resultIds, String kind) {
        if (id <= 0 || id >= bound) {
            throw new IllegalArgumentException("SPIR-V " + kind + " result id exceeds id bound");
        }
        if (!resultIds.add(id)) {
            throw new IllegalArgumentException("Duplicate SPIR-V result id " + id
                    + " among reflected declarations");
        }
    }
}
