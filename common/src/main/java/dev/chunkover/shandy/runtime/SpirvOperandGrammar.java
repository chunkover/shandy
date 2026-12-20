package dev.chunkover.shandy.runtime;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;

/**
 * Declarative operand layouts for selected core SPIR-V instructions.
 *
 * <p>The layout vocabulary mirrors the Khronos machine-readable grammar's
 * Id, Literal, LiteralString and Composite operand categories. This initial
 * table intentionally covers the instruction families whose variable-length
 * operands are currently validated by Shandy; it is not the complete Khronos
 * grammar.</p>
 */
final class SpirvOperandGrammar {
    private enum Kind {
        ID,
        LITERAL,
        STRING,
        PAIR_ID_ID,
        PAIR_LITERAL_ID,
        PAIR_ID_LITERAL
    }

    private enum Quantifier {
        ONE,
        OPTIONAL,
        ZERO_OR_MORE
    }

    private record Operand(Kind kind, Quantifier quantifier) {
        private static Operand one(Kind kind) {
            return new Operand(kind, Quantifier.ONE);
        }

        private static Operand optional(Kind kind) {
            return new Operand(kind, Quantifier.OPTIONAL);
        }

        private static Operand many(Kind kind) {
            return new Operand(kind, Quantifier.ZERO_OR_MORE);
        }
    }

    private record Instruction(int opcode, int firstOperandWord, Operand[] operands) {}

    private static final Operand ID = Operand.one(Kind.ID);
    private static final Operand LITERAL = Operand.one(Kind.LITERAL);
    private static final Operand STRING = Operand.one(Kind.STRING);
    private static final Map<Integer, Instruction> INSTRUCTIONS = Map.of(
            // OpEntryPoint: ExecutionModel, EntryPoint function, name, interface IDs*
            15, instruction(15, 1, LITERAL, ID, STRING, Operand.many(Kind.ID)),
            // OpExtInst: result type/result ID are followed by set, instruction, operands*
            12, instruction(12, 3, ID, LITERAL, Operand.many(Kind.ID)),
            // OpExecutionModeId: entry point, mode, ID parameters*
            331, instruction(331, 1, ID, LITERAL, Operand.many(Kind.ID)),
            // OpGroupDecorate: decoration group, target IDs*
            74, instruction(74, 1, ID, Operand.many(Kind.ID)),
            // OpGroupMemberDecorate: group, (target ID, member literal)*
            75, instruction(75, 1, ID, Operand.many(Kind.PAIR_ID_LITERAL)),
            // OpPhi: (value ID, parent block ID)+
            245, instruction(245, 3, Operand.many(Kind.PAIR_ID_ID)),
            // OpSwitch: selector ID, default label ID, (case literal, target ID)*
            251, instruction(251, 1, ID, ID, Operand.many(Kind.PAIR_LITERAL_ID))
    );

    private SpirvOperandGrammar() {}

    private static Instruction instruction(int opcode, int firstOperandWord, Operand... operands) {
        return new Instruction(opcode, firstOperandWord, operands);
    }

    /**
     * Parses an instruction when this table has an operand layout for it.
     *
     * @return true when the opcode is handled by this table
     */
    static boolean collectReferences(ByteBuffer code, int start, int cursor, int count,
            int opcode, int bound, List<Integer> references) {
        Instruction instruction = INSTRUCTIONS.get(opcode);
        if (instruction == null) return false;

        int index = instruction.firstOperandWord();
        for (int operandIndex = 0; operandIndex < instruction.operands().length; operandIndex++) {
            Operand operand = instruction.operands()[operandIndex];
            boolean repeated = operand.quantifier() == Quantifier.ZERO_OR_MORE;
            boolean optional = operand.quantifier() == Quantifier.OPTIONAL;

            if (repeated) {
                while (index < count) {
                    index = consume(code, start, cursor, count, opcode, operand.kind(),
                            index, bound, references);
                }
            } else if (index < count) {
                index = consume(code, start, cursor, count, opcode, operand.kind(),
                        index, bound, references);
            } else if (!optional) {
                throw malformed(opcode, "missing required operand");
            }
        }

        if (index != count) throw malformed(opcode, "unexpected trailing operands");
        return true;
    }

    private static int consume(ByteBuffer code, int start, int cursor, int count, int opcode,
            Kind kind, int index, int bound, List<Integer> references) {
        return switch (kind) {
            case ID -> {
                addReference(word(code, start, cursor + index), bound, opcode, references);
                yield index + 1;
            }
            case LITERAL -> index + 1;
            case STRING -> consumeString(code, start, cursor, count, opcode, index);
            case PAIR_ID_ID -> {
                requireWords(index, count, 2, opcode);
                addReference(word(code, start, cursor + index), bound, opcode, references);
                addReference(word(code, start, cursor + index + 1), bound, opcode, references);
                yield index + 2;
            }
            case PAIR_LITERAL_ID -> {
                requireWords(index, count, 2, opcode);
                addReference(word(code, start, cursor + index + 1), bound, opcode, references);
                yield index + 2;
            }
            case PAIR_ID_LITERAL -> {
                requireWords(index, count, 2, opcode);
                addReference(word(code, start, cursor + index), bound, opcode, references);
                yield index + 2;
            }
        };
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
        if (count - index < required) throw malformed(opcode, "incomplete composite operand");
    }

    private static IllegalArgumentException malformed(int opcode, String reason) {
        return new IllegalArgumentException("Malformed SPIR-V instruction opcode " + opcode
                + ": " + reason);
    }

    private static int word(ByteBuffer code, int start, int index) {
        return code.getInt(start + index * Integer.BYTES);
    }
}
