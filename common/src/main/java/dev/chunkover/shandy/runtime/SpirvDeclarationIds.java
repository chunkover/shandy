package dev.chunkover.shandy.runtime;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashSet;
import java.util.Set;

/**
 * Checks result-id uniqueness for SPIR-V instruction families whose result
 * operand positions are explicitly understood by Shandy's reflection layer.
 *
 * <p>This is not a complete SPIR-V grammar validator. It covers core type,
 * constant, variable, module-debug/decorative, and selected function/control
 * declarations. Other executable instructions and extension instruction sets
 * still require their own grammar before their result IDs can be checked.</p>
 */
final class SpirvDeclarationIds {
    private static final int FIRST_TYPE_OPCODE = 19;
    private static final int LAST_TYPE_OPCODE = 38;
    private static final int FIRST_CONSTANT_OPCODE = 41;
    private static final int LAST_CONSTANT_OPCODE = 46;
    private static final int FIRST_SPEC_CONSTANT_OPCODE = 48;
    private static final int LAST_SPEC_CONSTANT_OPCODE = 52;
    private static final int OP_STRING = 7;
    private static final int OP_EXT_INST_IMPORT = 11;
    private static final int OP_FUNCTION = 54;
    private static final int OP_FUNCTION_PARAMETER = 55;
    private static final int OP_FUNCTION_CALL = 57;
    private static final int OP_VARIABLE = 59;
    private static final int OP_DECORATION_GROUP = 73;
    private static final int OP_LABEL = 248;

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
                requireMinimumWords(wordCount, 2, "type declaration opcode " + opcode);
                define(word(code, start, cursor + 1), bound, resultIds, "type declaration");
            } else if (isConstantOpcode(opcode)) {
                requireMinimumWords(wordCount, 3, "constant declaration opcode " + opcode);
                define(word(code, start, cursor + 2), bound, resultIds, "constant declaration");
            } else if (opcode == OP_VARIABLE) {
                requireMinimumWords(wordCount, 4, "OpVariable declaration");
                define(word(code, start, cursor + 2), bound, resultIds, "variable declaration");
            } else if (opcode == OP_STRING) {
                requireMinimumWords(wordCount, 3, "OpString");
                define(word(code, start, cursor + 1), bound, resultIds, "debug string");
            } else if (opcode == OP_EXT_INST_IMPORT) {
                requireMinimumWords(wordCount, 3, "OpExtInstImport");
                define(word(code, start, cursor + 1), bound, resultIds, "extended instruction import");
            } else if (opcode == OP_FUNCTION) {
                requireMinimumWords(wordCount, 5, "OpFunction");
                define(word(code, start, cursor + 2), bound, resultIds, "function");
            } else if (opcode == OP_FUNCTION_PARAMETER) {
                requireMinimumWords(wordCount, 3, "OpFunctionParameter");
                define(word(code, start, cursor + 2), bound, resultIds, "function parameter");
            } else if (opcode == OP_FUNCTION_CALL) {
                requireMinimumWords(wordCount, 4, "OpFunctionCall");
                define(word(code, start, cursor + 2), bound, resultIds, "function call");
            } else if (opcode == OP_DECORATION_GROUP) {
                requireMinimumWords(wordCount, 2, "OpDecorationGroup");
                define(word(code, start, cursor + 1), bound, resultIds, "decoration group");
            } else if (opcode == OP_LABEL) {
                requireMinimumWords(wordCount, 2, "OpLabel");
                define(word(code, start, cursor + 1), bound, resultIds, "basic block label");
            }
            cursor += wordCount;
        }
    }

    private static int word(ByteBuffer code, int start, int index) {
        return code.getInt(start + index * Integer.BYTES);
    }

    private static void requireMinimumWords(int actual, int minimum, String instruction) {
        if (actual < minimum) {
            throw new IllegalArgumentException("Malformed " + instruction);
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
                    + " among recognized result-producing instructions");
        }
    }
}
