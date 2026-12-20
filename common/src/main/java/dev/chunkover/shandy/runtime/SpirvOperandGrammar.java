package dev.chunkover.shandy.runtime;

import java.nio.ByteBuffer;
import java.util.List;

/**
 * Parses selected SPIR-V instruction operands using layouts generated from the
 * pinned Khronos core grammar. This is a partial reference validator, not a
 * complete SPIR-V grammar or semantic validator.
 */
final class SpirvOperandGrammar {
    private SpirvOperandGrammar() {}

    /**
     * Parses an instruction when a generated operand layout is available.
     *
     * @return true when the opcode is handled by the generated table
     */
    static boolean collectReferences(ByteBuffer code, int start, int cursor, int count,
            int opcode, int bound, List<Integer> references) {
        SpirvOperandGrammarData.InstructionLayout layout =
                SpirvOperandGrammarData.instruction(opcode);
        if (layout == null) return false;

        int index = layout.firstOperandWord();
        String[] operands = layout.operands();
        for (String operand : operands) {
            char suffix = operand.charAt(operand.length() - 1);
            String kind = suffix == '?' || suffix == '*' || suffix == '+'
                    ? operand.substring(0, operand.length() - 1) : operand;
            if (suffix == '*') {
                while (index < count) {
                    int next = consumeOperandKind(code, start, cursor, count, opcode,
                            kind, index, bound, references);
                    if (next <= index) {
                        throw malformed(opcode, "repeated operand consumed no words");
                    }
                    index = next;
                }
            } else if (suffix == '+') {
                int before = index;
                while (index < count) {
                    int next = consumeOperandKind(code, start, cursor, count, opcode,
                            kind, index, bound, references);
                    if (next <= index) {
                        throw malformed(opcode, "repeated operand consumed no words");
                    }
                    index = next;
                }
                if (index == before) throw malformed(opcode, "missing repeated operand");
            } else if (suffix == '?') {
                if (index < count) {
                    index = consumeOperandKind(code, start, cursor, count, opcode,
                            kind, index, bound, references);
                }
            } else {
                index = consumeOperandKind(code, start, cursor, count, opcode,
                        kind, index, bound, references);
            }
        }

        if (index != count) throw malformed(opcode, "unexpected trailing operands");
        if (opcode == 245 && count < layout.firstOperandWord() + 2) {
            throw malformed(opcode, "at least one incoming value/block pair is required");
        }
        if (opcode == 250 && count - layout.firstOperandWord() != 3
                && count - layout.firstOperandWord() != 5) {
            throw malformed(opcode, "branch weights must be absent or contain two literals");
        }
        return true;
    }

    private static int consumeOperandKind(ByteBuffer code, int start, int cursor, int count,
            int opcode, String kind, int index, int bound, List<Integer> references) {
        String category = SpirvOperandGrammarData.category(kind);
        if (category == null) throw malformed(opcode, "unknown operand kind " + kind);
        return switch (category) {
            case "Id" -> {
                requireWords(index, count, 1, opcode);
                addReference(word(code, start, cursor + index), bound, opcode, references);
                yield index + 1;
            }
            case "Literal" -> {
                if ("LiteralString".equals(kind)) {
                    yield consumeString(code, start, cursor, count, opcode, index);
                }
                requireWords(index, count, 1, opcode);
                yield index + 1;
            }
            case "ValueEnum", "BitEnum" ->
                consumeEnum(code, start, cursor, count, opcode, kind, index, bound, references);
            case "Composite" -> {
                String[] bases = SpirvOperandGrammarData.composite(kind);
                if (bases == null) throw malformed(opcode, "missing composite definition " + kind);
                int next = index;
                for (String base : bases) {
                    next = consumeOperandKind(code, start, cursor, count, opcode,
                            base, next, bound, references);
                }
                yield next;
            }
            default -> throw malformed(opcode, "unsupported operand category " + category);
        };
    }

    private static int consumeEnum(ByteBuffer code, int start, int cursor, int count,
            int opcode, String kind, int index, int bound, List<Integer> references) {
        requireWords(index, count, 1, opcode);
        int value = word(code, start, cursor + index);
        String[] parameters = SpirvOperandGrammarData.parameters(kind, value);
        if (parameters == null) {
            throw malformed(opcode, "unknown " + kind + " enumerant or bit mask " + value);
        }

        int next = index + 1;
        for (String parameter : parameters) {
            char suffix = parameter.charAt(parameter.length() - 1);
            String parameterKind = suffix == '?' || suffix == '*' || suffix == '+'
                    ? parameter.substring(0, parameter.length() - 1) : parameter;
            if ("ExecutionMode".equals(kind) && opcode == 16
                    && "IdRef".equals(parameterKind)) {
                throw malformed(opcode, "OpExecutionMode requires literal execution-mode parameters");
            }
            if ("ExecutionMode".equals(kind) && opcode == 331
                    && !"IdRef".equals(parameterKind)) {
                throw malformed(opcode, "OpExecutionModeId requires ID execution-mode parameters");
            }

            if (suffix == '*') {
                while (next < count) {
                    int consumed = consumeOperandKind(code, start, cursor, count, opcode,
                            parameterKind, next, bound, references);
                    if (consumed <= next) {
                        throw malformed(opcode, "repeated enum parameter consumed no words");
                    }
                    next = consumed;
                }
            } else if (suffix == '+') {
                int before = next;
                while (next < count) {
                    int consumed = consumeOperandKind(code, start, cursor, count, opcode,
                            parameterKind, next, bound, references);
                    if (consumed <= next) {
                        throw malformed(opcode, "repeated enum parameter consumed no words");
                    }
                    next = consumed;
                }
                if (next == before) throw malformed(opcode, "missing enum parameter");
            } else if (suffix == '?') {
                if (next < count) {
                    next = consumeOperandKind(code, start, cursor, count, opcode,
                            parameterKind, next, bound, references);
                }
            } else {
                next = consumeOperandKind(code, start, cursor, count, opcode,
                        parameterKind, next, bound, references);
            }
        }
        return next;
    }

    private static int consumeString(ByteBuffer code, int start, int cursor, int count,
            int opcode, int index) {
        int wordIndex = index;
        boolean terminated = false;
        while (wordIndex < count && !terminated) {
            int packed = word(code, start, cursor + wordIndex);
            for (int byteIndex = 0; byteIndex < Integer.BYTES; byteIndex++) {
                int value = (packed >>> (byteIndex * Byte.SIZE)) & 0xff;
                if (value == 0) {
                    int paddingMask = -1 << ((byteIndex + 1) * Byte.SIZE);
                    if (byteIndex < Integer.BYTES - 1 && (packed & paddingMask) != 0) {
                        throw malformed(opcode, "non-zero string padding");
                    }
                    terminated = true;
                    break;
                }
            }
            wordIndex++;
        }
        if (!terminated) throw malformed(opcode, "unterminated literal string");
        return wordIndex;
    }

    private static void addReference(int id, int bound, int opcode, List<Integer> references) {
        if (id <= 0 || id >= bound) {
            throw new IllegalArgumentException("SPIR-V reference for opcode " + opcode
                    + " exceeds id bound");
        }
        references.add(id);
    }

    private static void requireWords(int index, int count, int required, int opcode) {
        if (count - index < required) throw malformed(opcode, "incomplete operand");
    }

    private static IllegalArgumentException malformed(int opcode, String reason) {
        return new IllegalArgumentException("Malformed SPIR-V instruction opcode " + opcode
                + ": " + reason);
    }

    private static int word(ByteBuffer code, int start, int index) {
        return code.getInt(start + index * Integer.BYTES);
    }
}
