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
        EXECUTION_MODEL,
        EXECUTION_MODE,
        DECORATION,
        STORAGE_CLASS,
        MEMORY_ACCESS,
        FUNCTION_CONTROL,
        SELECTION_CONTROL,
        LOOP_CONTROL,
        PAIR_ID_ID,
        PAIR_LITERAL_ID,
        PAIR_ID_LITERAL,
        PAIR_LITERAL_LITERAL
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
    private static final Map<Integer, Instruction> INSTRUCTIONS = Map.ofEntries(
            // OpEntryPoint: ExecutionModel, EntryPoint function, name, interface IDs*
            Map.entry(15, instruction(15, 1, Operand.one(Kind.EXECUTION_MODEL), ID, STRING, Operand.many(Kind.ID))),
            // OpExtInst: result type/result ID are followed by set, instruction, operands*
            Map.entry(12, instruction(12, 3, ID, LITERAL, Operand.many(Kind.ID))),
            // OpExecutionMode / OpExecutionModeId: enum parameters come from the
            // selected ExecutionMode enumerant in the pinned Khronos grammar.
            Map.entry(16, instruction(16, 1, ID, Operand.one(Kind.EXECUTION_MODE))),
            Map.entry(331, instruction(331, 1, ID, Operand.one(Kind.EXECUTION_MODE))),
            // OpDecorate / OpMemberDecorate: target, optional member index, decoration.
            Map.entry(71, instruction(71, 1, ID, Operand.one(Kind.DECORATION))),
            Map.entry(72, instruction(72, 1, ID, LITERAL, Operand.one(Kind.DECORATION))),
            // OpGroupDecorate: decoration group, target IDs*
            Map.entry(74, instruction(74, 1, ID, Operand.many(Kind.ID))),
            // OpGroupMemberDecorate: group, (target ID, member literal)*
            Map.entry(75, instruction(75, 1, ID, Operand.many(Kind.PAIR_ID_LITERAL))),
            // OpPhi: (value ID, parent block ID)+
            Map.entry(245, instruction(245, 3, Operand.many(Kind.PAIR_ID_ID))),
            // OpBranch and OpBranchConditional.
            Map.entry(249, instruction(249, 1, ID)),
            Map.entry(250, instruction(250, 1, ID, ID, ID, Operand.optional(Kind.PAIR_LITERAL_LITERAL))),
            // Memory and pointer instructions.
            Map.entry(59, instruction(59, 3, Operand.one(Kind.STORAGE_CLASS), Operand.optional(Kind.ID))),
            Map.entry(61, instruction(61, 3, ID, Operand.optional(Kind.MEMORY_ACCESS))),
            Map.entry(62, instruction(62, 1, ID, ID, Operand.optional(Kind.MEMORY_ACCESS))),
            Map.entry(63, instruction(63, 1, ID, ID,
                    Operand.optional(Kind.MEMORY_ACCESS), Operand.optional(Kind.MEMORY_ACCESS))),
            Map.entry(64, instruction(64, 1, ID, ID, ID,
                    Operand.optional(Kind.MEMORY_ACCESS), Operand.optional(Kind.MEMORY_ACCESS))),
            Map.entry(65, instruction(65, 3, ID, Operand.many(Kind.ID))),
            Map.entry(66, instruction(66, 3, ID, Operand.many(Kind.ID))),
            Map.entry(67, instruction(67, 3, ID, ID, Operand.many(Kind.ID))),
            Map.entry(70, instruction(70, 3, ID, LITERAL)),
            // Function and structured-control-flow instructions.
            Map.entry(54, instruction(54, 3, Operand.one(Kind.FUNCTION_CONTROL), ID)),
            Map.entry(55, instruction(55, 3)),
            Map.entry(57, instruction(57, 3, ID, Operand.many(Kind.ID))),
            Map.entry(246, instruction(246, 1, ID, ID, Operand.one(Kind.LOOP_CONTROL))),
            Map.entry(247, instruction(247, 1, ID, Operand.one(Kind.SELECTION_CONTROL))),
            Map.entry(254, instruction(254, 1, ID))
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
        if (opcode == 245 && count < 5) {
            throw malformed(opcode, "at least one incoming value/block pair is required");
        }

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
            case EXECUTION_MODEL -> consumeEnum(code, start, cursor, count, opcode,
                    "ExecutionModel", index, bound, references);
            case EXECUTION_MODE -> consumeEnum(code, start, cursor, count, opcode,
                    "ExecutionMode", index, bound, references);
            case DECORATION -> consumeEnum(code, start, cursor, count, opcode,
                    "Decoration", index, bound, references);
            case STORAGE_CLASS -> consumeEnum(code, start, cursor, count, opcode,
                    "StorageClass", index, bound, references);
            case MEMORY_ACCESS -> consumeEnum(code, start, cursor, count, opcode,
                    "MemoryAccess", index, bound, references);
            case FUNCTION_CONTROL -> consumeEnum(code, start, cursor, count, opcode,
                    "FunctionControl", index, bound, references);
            case SELECTION_CONTROL -> consumeEnum(code, start, cursor, count, opcode,
                    "SelectionControl", index, bound, references);
            case LOOP_CONTROL -> consumeEnum(code, start, cursor, count, opcode,
                    "LoopControl", index, bound, references);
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
            case PAIR_LITERAL_LITERAL -> {
                requireWords(index, count, 2, opcode);
                yield index + 2;
            }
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
            String parameterKind = suffix == '?' || suffix == '*'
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
                    next = consumeOperandKind(code, start, cursor, count, opcode,
                            parameterKind, next, bound, references);
                }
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
