package dev.chunkover.shandy.runtime;

import java.util.ArrayList;
import java.util.List;

/**
 * Generated operand metadata from Khronos SPIR-V 1.6 revision 9.
 *
 * <p>Source: KhronosGroup/SPIRV-Headers,
 * include/spirv/unified1/spirv.core.grammar.json at SPIRV-Headers
 * commit 7944ae8122329d77f6618b5984bd95335828eb1a. Regenerate with
 * tools/generate_spirv_operand_grammar.py.</p>
 */
final class SpirvOperandGrammarData {
    private static final String[] EMPTY = new String[0];
    private static final int[] EMPTY_CAPABILITIES = new int[0];
    private static final int[] EMPTY_INDICES = new int[0];

    private SpirvOperandGrammarData() {}

    record InstructionLayout(int firstOperandWord, String[] operands) {}

    static InstructionLayout instruction(int opcode) {
        return switch (opcode) {
            case 12 -> new InstructionLayout(3, new String[] { "IdRef", "LiteralExtInstInteger", "IdRef*" });
            case 15 -> new InstructionLayout(1, new String[] { "ExecutionModel", "IdRef", "LiteralString", "IdRef*" });
            case 16 -> new InstructionLayout(1, new String[] { "IdRef", "ExecutionMode" });
            case 54 -> new InstructionLayout(3, new String[] { "FunctionControl", "IdRef" });
            case 55 -> new InstructionLayout(3, EMPTY);
            case 57 -> new InstructionLayout(3, new String[] { "IdRef", "IdRef*" });
            case 59 -> new InstructionLayout(3, new String[] { "StorageClass", "IdRef?" });
            case 61 -> new InstructionLayout(3, new String[] { "IdRef", "MemoryAccess?" });
            case 62 -> new InstructionLayout(1, new String[] { "IdRef", "IdRef", "MemoryAccess?" });
            case 63 -> new InstructionLayout(1, new String[] { "IdRef", "IdRef", "MemoryAccess?", "MemoryAccess?" });
            case 64 -> new InstructionLayout(1, new String[] { "IdRef", "IdRef", "IdRef", "MemoryAccess?", "MemoryAccess?" });
            case 65 -> new InstructionLayout(3, new String[] { "IdRef", "IdRef*" });
            case 66 -> new InstructionLayout(3, new String[] { "IdRef", "IdRef*" });
            case 67 -> new InstructionLayout(3, new String[] { "IdRef", "IdRef", "IdRef*" });
            case 68 -> new InstructionLayout(3, new String[] { "IdRef", "LiteralInteger" });
            case 70 -> new InstructionLayout(3, new String[] { "IdRef", "IdRef", "IdRef*" });
            case 71 -> new InstructionLayout(1, new String[] { "IdRef", "Decoration" });
            case 72 -> new InstructionLayout(1, new String[] { "IdRef", "LiteralInteger", "Decoration" });
            case 74 -> new InstructionLayout(1, new String[] { "IdRef", "IdRef*" });
            case 75 -> new InstructionLayout(1, new String[] { "IdRef", "PairIdRefLiteralInteger*" });
            case 87 -> new InstructionLayout(3, new String[] { "IdRef", "IdRef", "ImageOperands?" });
            case 88 -> new InstructionLayout(3, new String[] { "IdRef", "IdRef", "ImageOperands" });
            case 89 -> new InstructionLayout(3, new String[] { "IdRef", "IdRef", "IdRef", "ImageOperands?" });
            case 90 -> new InstructionLayout(3, new String[] { "IdRef", "IdRef", "IdRef", "ImageOperands" });
            case 91 -> new InstructionLayout(3, new String[] { "IdRef", "IdRef", "ImageOperands?" });
            case 92 -> new InstructionLayout(3, new String[] { "IdRef", "IdRef", "ImageOperands" });
            case 93 -> new InstructionLayout(3, new String[] { "IdRef", "IdRef", "IdRef", "ImageOperands?" });
            case 94 -> new InstructionLayout(3, new String[] { "IdRef", "IdRef", "IdRef", "ImageOperands" });
            case 245 -> new InstructionLayout(3, new String[] { "PairIdRefIdRef*" });
            case 246 -> new InstructionLayout(1, new String[] { "IdRef", "IdRef", "LoopControl" });
            case 247 -> new InstructionLayout(1, new String[] { "IdRef", "SelectionControl" });
            case 249 -> new InstructionLayout(1, new String[] { "IdRef" });
            case 250 -> new InstructionLayout(1, new String[] { "IdRef", "IdRef", "IdRef", "LiteralInteger*" });
            case 254 -> new InstructionLayout(1, new String[] { "IdRef" });
            case 331 -> new InstructionLayout(1, new String[] { "IdRef", "ExecutionMode" });
            case 4456 -> new InstructionLayout(1,
                    new String[] { "IdRef", "IdScope", "IdRef", "IdRef", "IdRef" });
            default -> null;
        };
    }

    /** Returns encoded word indices for ID operands of the requested grammar kind. */
    static int[] instructionIdOperandIndices(int opcode, String kind) {
        return switch (opcode) {
            case 224 -> switch (kind) {
                case "IdScope" -> new int[] { 1, 2 };
                case "IdMemorySemantics" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 225 -> switch (kind) {
                case "IdScope" -> new int[] { 1 };
                case "IdMemorySemantics" -> new int[] { 2 };
                default -> EMPTY_INDICES;
            };
            case 227 -> switch (kind) {
                case "IdScope" -> new int[] { 4 };
                case "IdMemorySemantics" -> new int[] { 5 };
                default -> EMPTY_INDICES;
            };
            case 228 -> switch (kind) {
                case "IdScope" -> new int[] { 2 };
                case "IdMemorySemantics" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 229 -> switch (kind) {
                case "IdScope" -> new int[] { 4 };
                case "IdMemorySemantics" -> new int[] { 5 };
                default -> EMPTY_INDICES;
            };
            case 230 -> switch (kind) {
                case "IdScope" -> new int[] { 4 };
                case "IdMemorySemantics" -> new int[] { 5, 6 };
                default -> EMPTY_INDICES;
            };
            case 231 -> switch (kind) {
                case "IdScope" -> new int[] { 4 };
                case "IdMemorySemantics" -> new int[] { 5, 6 };
                default -> EMPTY_INDICES;
            };
            case 232 -> switch (kind) {
                case "IdScope" -> new int[] { 4 };
                case "IdMemorySemantics" -> new int[] { 5 };
                default -> EMPTY_INDICES;
            };
            case 233 -> switch (kind) {
                case "IdScope" -> new int[] { 4 };
                case "IdMemorySemantics" -> new int[] { 5 };
                default -> EMPTY_INDICES;
            };
            case 234 -> switch (kind) {
                case "IdScope" -> new int[] { 4 };
                case "IdMemorySemantics" -> new int[] { 5 };
                default -> EMPTY_INDICES;
            };
            case 235 -> switch (kind) {
                case "IdScope" -> new int[] { 4 };
                case "IdMemorySemantics" -> new int[] { 5 };
                default -> EMPTY_INDICES;
            };
            case 236 -> switch (kind) {
                case "IdScope" -> new int[] { 4 };
                case "IdMemorySemantics" -> new int[] { 5 };
                default -> EMPTY_INDICES;
            };
            case 237 -> switch (kind) {
                case "IdScope" -> new int[] { 4 };
                case "IdMemorySemantics" -> new int[] { 5 };
                default -> EMPTY_INDICES;
            };
            case 238 -> switch (kind) {
                case "IdScope" -> new int[] { 4 };
                case "IdMemorySemantics" -> new int[] { 5 };
                default -> EMPTY_INDICES;
            };
            case 239 -> switch (kind) {
                case "IdScope" -> new int[] { 4 };
                case "IdMemorySemantics" -> new int[] { 5 };
                default -> EMPTY_INDICES;
            };
            case 240 -> switch (kind) {
                case "IdScope" -> new int[] { 4 };
                case "IdMemorySemantics" -> new int[] { 5 };
                default -> EMPTY_INDICES;
            };
            case 241 -> switch (kind) {
                case "IdScope" -> new int[] { 4 };
                case "IdMemorySemantics" -> new int[] { 5 };
                default -> EMPTY_INDICES;
            };
            case 242 -> switch (kind) {
                case "IdScope" -> new int[] { 4 };
                case "IdMemorySemantics" -> new int[] { 5 };
                default -> EMPTY_INDICES;
            };
            case 259 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 260 -> switch (kind) {
                case "IdScope" -> new int[] { 1 };
                default -> EMPTY_INDICES;
            };
            case 261 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 262 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 263 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 264 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 265 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 266 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 267 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 268 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 269 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 270 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 271 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 285 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 286 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 287 -> switch (kind) {
                case "IdScope" -> new int[] { 1 };
                default -> EMPTY_INDICES;
            };
            case 288 -> switch (kind) {
                case "IdScope" -> new int[] { 1 };
                default -> EMPTY_INDICES;
            };
            case 318 -> switch (kind) {
                case "IdScope" -> new int[] { 4 };
                case "IdMemorySemantics" -> new int[] { 5 };
                default -> EMPTY_INDICES;
            };
            case 319 -> switch (kind) {
                case "IdScope" -> new int[] { 2 };
                case "IdMemorySemantics" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 329 -> switch (kind) {
                case "IdScope" -> new int[] { 2 };
                case "IdMemorySemantics" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 333 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 334 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 335 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 336 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 337 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 338 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 339 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 340 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 341 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 342 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 343 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 344 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 345 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 346 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 347 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 348 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 349 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 350 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 351 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 352 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 353 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 354 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 355 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 356 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 357 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 358 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 359 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 360 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 361 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 362 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 363 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 364 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 365 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 366 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 4431 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 4456 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 5000 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 5001 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 5002 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 5003 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 5004 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 5005 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 5006 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 5007 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 5056 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 5074 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 5358 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 5614 -> switch (kind) {
                case "IdScope" -> new int[] { 4 };
                case "IdMemorySemantics" -> new int[] { 5 };
                default -> EMPTY_INDICES;
            };
            case 5615 -> switch (kind) {
                case "IdScope" -> new int[] { 4 };
                case "IdMemorySemantics" -> new int[] { 5 };
                default -> EMPTY_INDICES;
            };
            case 6035 -> switch (kind) {
                case "IdScope" -> new int[] { 4 };
                case "IdMemorySemantics" -> new int[] { 5 };
                default -> EMPTY_INDICES;
            };
            case 6142 -> switch (kind) {
                case "IdScope" -> new int[] { 1, 2 };
                case "IdMemorySemantics" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 6143 -> switch (kind) {
                case "IdScope" -> new int[] { 1, 2 };
                case "IdMemorySemantics" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 6401 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 6402 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 6403 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 6404 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 6405 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 6406 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 6407 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            case 6408 -> switch (kind) {
                case "IdScope" -> new int[] { 3 };
                default -> EMPTY_INDICES;
            };
            default -> EMPTY_INDICES;
        };
    }

    /** Returns fixed encoded word indices for MemoryAccess operands. */
    static int[] instructionMemoryAccessOperandIndices(int opcode) {
        return switch (opcode) {
            case 61 -> new int[] { 4 };
            case 62 -> new int[] { 3 };
            case 63 -> new int[] { 3 };
            case 64 -> new int[] { 4 };
            case 4434 -> new int[] { 10 };
            case 5302 -> new int[] { 5 };
            case 5303 -> new int[] { 4 };
            case 5359 -> new int[] { 6 };
            case 5360 -> new int[] { 5 };
            case 5367 -> new int[] { 6 };
            case 5368 -> new int[] { 4 };
            case 6221 -> new int[] { 3 };
            case 6258 -> new int[] { 6 };
            case 6259 -> new int[] { 4 };
            default -> EMPTY_INDICES;
        };
    }

    /** Returns the capabilities implicitly required by a declared capability. */
    static int[] capabilityDependencies(int capability) {
        return switch (capability) {
            case 1 -> new int[] { 0 };
            case 2 -> new int[] { 1 };
            case 3 -> new int[] { 1 };
            case 7 -> new int[] { 6 };
            case 8 -> new int[] { 6 };
            case 12 -> new int[] { 11 };
            case 13 -> new int[] { 6 };
            case 14 -> new int[] { 13 };
            case 15 -> new int[] { 13 };
            case 17 -> new int[] { 6 };
            case 19 -> new int[] { 6 };
            case 20 -> new int[] { 6 };
            case 21 -> new int[] { 1 };
            case 23 -> new int[] { 3 };
            case 24 -> new int[] { 2 };
            case 25 -> new int[] { 1 };
            case 27 -> new int[] { 1 };
            case 28 -> new int[] { 1 };
            case 29 -> new int[] { 1 };
            case 30 -> new int[] { 1 };
            case 31 -> new int[] { 1 };
            case 32 -> new int[] { 1 };
            case 33 -> new int[] { 1 };
            case 34 -> new int[] { 45 };
            case 35 -> new int[] { 1 };
            case 36 -> new int[] { 37 };
            case 37 -> new int[] { 1 };
            case 38 -> new int[] { 4 };
            case 40 -> new int[] { 1 };
            case 41 -> new int[] { 1 };
            case 42 -> new int[] { 1 };
            case 44 -> new int[] { 43 };
            case 45 -> new int[] { 1 };
            case 47 -> new int[] { 46 };
            case 48 -> new int[] { 1 };
            case 49 -> new int[] { 1 };
            case 50 -> new int[] { 1 };
            case 51 -> new int[] { 1 };
            case 52 -> new int[] { 1 };
            case 53 -> new int[] { 1 };
            case 54 -> new int[] { 2 };
            case 55 -> new int[] { 1 };
            case 56 -> new int[] { 1 };
            case 57 -> new int[] { 2 };
            case 58 -> new int[] { 19 };
            case 59 -> new int[] { 6 };
            case 60 -> new int[] { 17 };
            case 62 -> new int[] { 61 };
            case 63 -> new int[] { 61 };
            case 64 -> new int[] { 61 };
            case 65 -> new int[] { 61 };
            case 66 -> new int[] { 61 };
            case 67 -> new int[] { 61 };
            case 68 -> new int[] { 61 };
            case 4213 -> new int[] { 4212, 6022 };
            case 4422 -> new int[] { 1 };
            case 4427 -> new int[] { 1 };
            case 4428 -> new int[] { 1 };
            case 4429 -> new int[] { 4428 };
            case 4430 -> new int[] { 4428 };
            case 4434 -> new int[] { 4433 };
            case 4439 -> new int[] { 1 };
            case 4441 -> new int[] { 1 };
            case 4442 -> new int[] { 4441 };
            case 4445 -> new int[] { 21 };
            case 4449 -> new int[] { 4448 };
            case 4471 -> new int[] { 1 };
            case 4472 -> new int[] { 1 };
            case 4478 -> new int[] { 4472, 4479 };
            case 4479 -> new int[] { 1 };
            case 4495 -> new int[] { 1 };
            case 4496 -> new int[] { 6022 };
            case 5008 -> new int[] { 1 };
            case 5009 -> new int[] { 1 };
            case 5010 -> new int[] { 1 };
            case 5013 -> new int[] { 1 };
            case 5015 -> new int[] { 1 };
            case 5016 -> new int[] { 11 };
            case 5067 -> new int[] { 1 };
            case 5114 -> new int[] { 5112, 6022 };
            case 5117 -> new int[] { 5116 };
            case 5118 -> new int[] { 5116, 6022 };
            case 5128 -> new int[] { 4473 };
            case 5181 -> new int[] { 5 };
            case 5191 -> new int[] { 4479 };
            case 5192 -> new int[] { 4472 };
            case 5249 -> new int[] { 35 };
            case 5251 -> new int[] { 2 };
            case 5254 -> new int[] { 57 };
            case 5255 -> new int[] { 5254 };
            case 5259 -> new int[] { 5255 };
            case 5260 -> new int[] { 4439 };
            case 5265 -> new int[] { 1 };
            case 5266 -> new int[] { 1 };
            case 5283 -> new int[] { 1 };
            case 5288 -> new int[] { 1 };
            case 5291 -> new int[] { 1 };
            case 5301 -> new int[] { 1 };
            case 5302 -> new int[] { 1 };
            case 5303 -> new int[] { 40 };
            case 5304 -> new int[] { 46 };
            case 5305 -> new int[] { 47 };
            case 5306 -> new int[] { 5301 };
            case 5307 -> new int[] { 5301 };
            case 5308 -> new int[] { 5301 };
            case 5309 -> new int[] { 5301 };
            case 5310 -> new int[] { 40, 5301 };
            case 5311 -> new int[] { 46, 5301 };
            case 5312 -> new int[] { 47, 5301 };
            case 5336 -> new int[] { 1 };
            case 5340 -> new int[] { 1 };
            case 5341 -> new int[] { 1 };
            case 5347 -> new int[] { 1 };
            case 5350 -> new int[] { 1 };
            case 5353 -> new int[] { 1 };
            case 5357 -> new int[] { 1 };
            case 5363 -> new int[] { 1 };
            case 5372 -> new int[] { 1 };
            case 5373 -> new int[] { 1 };
            case 5378 -> new int[] { 1 };
            case 5379 -> new int[] { 1 };
            case 5380 -> new int[] { 1 };
            case 5381 -> new int[] { 1 };
            case 5383 -> new int[] { 4479 };
            case 5388 -> new int[] { 4479 };
            case 5391 -> new int[] { 1 };
            case 5409 -> new int[] { 4479 };
            case 5423 -> new int[] { 1 };
            case 5437 -> new int[] { 4479 };
            case 5447 -> new int[] { 5434 };
            case 5453 -> new int[] { 1 };
            case 5455 -> new int[] { 5454 };
            case 5617 -> new int[] { 5619 };
            case 5837 -> new int[] { 6 };
            case 6017 -> new int[] { 39 };
            case 6026 -> new int[] { 61 };
            case 6032 -> new int[] { 1 };
            case 6150 -> new int[] { 5904 };
            case 6161 -> new int[] { 5897 };
            case 6226 -> new int[] { 5116 };
            case 6229 -> new int[] { 6228 };
            case 6230 -> new int[] { 6228 };
            case 6243 -> new int[] { 5817, 4473 };
            case 6246 -> new int[] { 6245 };
            case 6255 -> new int[] { 5116 };
            case 6256 -> new int[] { 5116 };
            case 6260 -> new int[] { 22 };
            case 6261 -> new int[] { 6260 };
            case 6262 -> new int[] { 5116 };
            case 6912 -> new int[] { 9 };
            case 6913 -> new int[] { 9 };
            case 6914 -> new int[] { 5116 };
            case 6915 -> new int[] { 4212 };
            default -> EMPTY_CAPABILITIES;
        };
    }

    /** Returns the capabilities required to use a specific non-Capability enumerant. */
    static int[] enumerantCapabilities(String kind, int value) {
        return switch (kind) {
            case "ImageOperands" -> switch (value) {
                case 1 -> new int[] { 1 };
                case 16 -> new int[] { 25 };
                case 32 -> new int[] { 25 };
                case 128 -> new int[] { 42 };
                case 256 -> new int[] { 5345 };
                case 512 -> new int[] { 5345 };
                case 1024 -> new int[] { 5345 };
                case 2048 -> new int[] { 5345 };
                default -> EMPTY_CAPABILITIES;
            };
            case "FPFastMathMode" -> switch (value) {
                case 65536 -> new int[] { 6029, 5837 };
                case 131072 -> new int[] { 6029, 5837 };
                case 262144 -> new int[] { 6029 };
                default -> EMPTY_CAPABILITIES;
            };
            case "LoopControl" -> switch (value) {
                case 65536 -> new int[] { 5888 };
                case 131072 -> new int[] { 5888 };
                case 262144 -> new int[] { 5888 };
                case 524288 -> new int[] { 5888 };
                case 1048576 -> new int[] { 5888 };
                case 2097152 -> new int[] { 5888 };
                case 4194304 -> new int[] { 5888 };
                case 8388608 -> new int[] { 5888 };
                case 16777216 -> new int[] { 5888 };
                case 33554432 -> new int[] { 5888 };
                default -> EMPTY_CAPABILITIES;
            };
            case "FunctionControl" -> switch (value) {
                case 65536 -> new int[] { 6094 };
                default -> EMPTY_CAPABILITIES;
            };
            case "MemorySemantics" -> switch (value) {
                case 64 -> new int[] { 1 };
                case 1024 -> new int[] { 21 };
                case 4096 -> new int[] { 5345 };
                case 8192 -> new int[] { 5345 };
                case 16384 -> new int[] { 5345 };
                case 32768 -> new int[] { 5345 };
                default -> EMPTY_CAPABILITIES;
            };
            case "MemoryAccess" -> switch (value) {
                case 8 -> new int[] { 5345 };
                case 16 -> new int[] { 5345 };
                case 32 -> new int[] { 5345 };
                case 65536 -> new int[] { 5910 };
                case 131072 -> new int[] { 5910 };
                default -> EMPTY_CAPABILITIES;
            };
            case "KernelProfilingInfo" -> switch (value) {
                case 1 -> new int[] { 6 };
                default -> EMPTY_CAPABILITIES;
            };
            case "RayFlags" -> switch (value) {
                case 0 -> new int[] { 4472, 4479 };
                case 1 -> new int[] { 4472, 4479 };
                case 2 -> new int[] { 4472, 4479 };
                case 4 -> new int[] { 4472, 4479 };
                case 8 -> new int[] { 4472, 4479 };
                case 16 -> new int[] { 4472, 4479 };
                case 32 -> new int[] { 4472, 4479 };
                case 64 -> new int[] { 4472, 4479 };
                case 128 -> new int[] { 4472, 4479 };
                case 256 -> new int[] { 4478 };
                case 512 -> new int[] { 4478 };
                case 1024 -> new int[] { 5381 };
                default -> EMPTY_CAPABILITIES;
            };
            case "FragmentShadingRate" -> switch (value) {
                case 1 -> new int[] { 4422 };
                case 2 -> new int[] { 4422 };
                case 4 -> new int[] { 4422 };
                case 8 -> new int[] { 4422 };
                default -> EMPTY_CAPABILITIES;
            };
            case "RawAccessChainOperands" -> switch (value) {
                case 1 -> new int[] { 5414 };
                case 2 -> new int[] { 5414 };
                default -> EMPTY_CAPABILITIES;
            };
            case "ExecutionModel" -> switch (value) {
                case 0 -> new int[] { 1 };
                case 1 -> new int[] { 3 };
                case 2 -> new int[] { 3 };
                case 3 -> new int[] { 2 };
                case 4 -> new int[] { 1 };
                case 5 -> new int[] { 1 };
                case 6 -> new int[] { 6 };
                case 5267 -> new int[] { 5266 };
                case 5268 -> new int[] { 5266 };
                case 5313 -> new int[] { 5340, 4479 };
                case 5314 -> new int[] { 5340, 4479 };
                case 5315 -> new int[] { 5340, 4479 };
                case 5316 -> new int[] { 5340, 4479 };
                case 5317 -> new int[] { 5340, 4479 };
                case 5318 -> new int[] { 5340, 4479 };
                case 5364 -> new int[] { 5283 };
                case 5365 -> new int[] { 5283 };
                default -> EMPTY_CAPABILITIES;
            };
            case "AddressingModel" -> switch (value) {
                case 1 -> new int[] { 4 };
                case 2 -> new int[] { 4 };
                case 5348 -> new int[] { 5347 };
                default -> EMPTY_CAPABILITIES;
            };
            case "MemoryModel" -> switch (value) {
                case 0 -> new int[] { 1 };
                case 1 -> new int[] { 1 };
                case 2 -> new int[] { 6 };
                case 3 -> new int[] { 5345 };
                default -> EMPTY_CAPABILITIES;
            };
            case "ExecutionMode" -> switch (value) {
                case 0 -> new int[] { 2 };
                case 1 -> new int[] { 3 };
                case 2 -> new int[] { 3 };
                case 3 -> new int[] { 3 };
                case 4 -> new int[] { 3 };
                case 5 -> new int[] { 3 };
                case 6 -> new int[] { 1 };
                case 7 -> new int[] { 1 };
                case 8 -> new int[] { 1 };
                case 9 -> new int[] { 1 };
                case 10 -> new int[] { 3 };
                case 11 -> new int[] { 53 };
                case 12 -> new int[] { 1 };
                case 14 -> new int[] { 1 };
                case 15 -> new int[] { 1 };
                case 16 -> new int[] { 1 };
                case 18 -> new int[] { 6 };
                case 19 -> new int[] { 2 };
                case 20 -> new int[] { 2 };
                case 21 -> new int[] { 2 };
                case 22 -> new int[] { 2, 3 };
                case 23 -> new int[] { 2 };
                case 24 -> new int[] { 3 };
                case 25 -> new int[] { 3 };
                case 26 -> new int[] { 2, 3, 5266, 5283 };
                case 27 -> new int[] { 2, 5266, 5283 };
                case 28 -> new int[] { 2 };
                case 29 -> new int[] { 2 };
                case 30 -> new int[] { 6 };
                case 31 -> new int[] { 6 };
                case 33 -> new int[] { 6 };
                case 34 -> new int[] { 6 };
                case 35 -> new int[] { 58 };
                case 36 -> new int[] { 58 };
                case 37 -> new int[] { 58 };
                case 39 -> new int[] { 6 };
                case 4169 -> new int[] { 4166 };
                case 4170 -> new int[] { 4167 };
                case 4171 -> new int[] { 4168 };
                case 4421 -> new int[] { 1 };
                case 4446 -> new int[] { 4447 };
                case 4459 -> new int[] { 4464 };
                case 4460 -> new int[] { 4465 };
                case 4461 -> new int[] { 4466 };
                case 4462 -> new int[] { 4467 };
                case 4463 -> new int[] { 4468 };
                case 4489 -> new int[] { 4495 };
                case 4490 -> new int[] { 4495 };
                case 4507 -> new int[] { 4506 };
                case 4508 -> new int[] { 4506 };
                case 5017 -> new int[] { 1 };
                case 5027 -> new int[] { 5013 };
                case 5069 -> new int[] { 5067 };
                case 5070 -> new int[] { 5067 };
                case 5071 -> new int[] { 5067 };
                case 5072 -> new int[] { 5067 };
                case 5073 -> new int[] { 5067 };
                case 5077 -> new int[] { 5067 };
                case 5079 -> new int[] { 5013 };
                case 5080 -> new int[] { 5013 };
                case 5081 -> new int[] { 5013 };
                case 5082 -> new int[] { 5013 };
                case 5083 -> new int[] { 5013 };
                case 5084 -> new int[] { 5013 };
                case 5088 -> new int[] { 5087 };
                case 5089 -> new int[] { 5087 };
                case 5102 -> new int[] { 5067 };
                case 5157 -> new int[] { 5156 };
                case 5269 -> new int[] { 5266, 5283 };
                case 5270 -> new int[] { 5266, 5283 };
                case 5289 -> new int[] { 5288 };
                case 5290 -> new int[] { 5350 };
                case 5298 -> new int[] { 5266, 5283 };
                case 5366 -> new int[] { 5378 };
                case 5367 -> new int[] { 5378 };
                case 5368 -> new int[] { 5363 };
                case 5369 -> new int[] { 5363 };
                case 5370 -> new int[] { 5372 };
                case 5371 -> new int[] { 5372 };
                case 5427 -> new int[] { 5426 };
                case 5452 -> new int[] { 5453 };
                case 5618 -> new int[] { 5617 };
                case 5620 -> new int[] { 5582 };
                case 5621 -> new int[] { 5582 };
                case 5622 -> new int[] { 5582 };
                case 5623 -> new int[] { 5582 };
                case 5893 -> new int[] { 5892 };
                case 5894 -> new int[] { 5892 };
                case 5895 -> new int[] { 5892 };
                case 5896 -> new int[] { 5897 };
                case 5903 -> new int[] { 5897 };
                case 6023 -> new int[] { 1 };
                case 6028 -> new int[] { 6029 };
                case 6031 -> new int[] { 6032 };
                case 6154 -> new int[] { 5897 };
                case 6160 -> new int[] { 6161 };
                case 6417 -> new int[] { 5617 };
                case 6461 -> new int[] { 6460 };
                case 6462 -> new int[] { 6460 };
                case 6463 -> new int[] { 6460 };
                default -> EMPTY_CAPABILITIES;
            };
            case "StorageClass" -> switch (value) {
                case 2 -> new int[] { 1 };
                case 3 -> new int[] { 1 };
                case 6 -> new int[] { 1, 5617 };
                case 8 -> new int[] { 38 };
                case 9 -> new int[] { 1 };
                case 10 -> new int[] { 21 };
                case 12 -> new int[] { 1 };
                case 4172 -> new int[] { 4166 };
                case 4491 -> new int[] { 4495 };
                case 5068 -> new int[] { 5067 };
                case 5328 -> new int[] { 5340, 4479 };
                case 5329 -> new int[] { 5340, 4479 };
                case 5338 -> new int[] { 5340, 4479 };
                case 5339 -> new int[] { 5340, 4479 };
                case 5342 -> new int[] { 5340, 4479 };
                case 5343 -> new int[] { 5340, 4479 };
                case 5349 -> new int[] { 5347 };
                case 5385 -> new int[] { 5383 };
                case 5402 -> new int[] { 5283 };
                case 5411 -> new int[] { 5388 };
                case 5605 -> new int[] { 5603 };
                case 5936 -> new int[] { 5935 };
                case 5937 -> new int[] { 5935 };
                default -> EMPTY_CAPABILITIES;
            };
            case "Dim" -> switch (value) {
                case 0 -> new int[] { 43 };
                case 3 -> new int[] { 1 };
                case 4 -> new int[] { 37 };
                case 5 -> new int[] { 46 };
                case 6 -> new int[] { 40 };
                case 4173 -> new int[] { 4166 };
                default -> EMPTY_CAPABILITIES;
            };
            case "ImageFormat" -> switch (value) {
                case 1 -> new int[] { 1 };
                case 2 -> new int[] { 1 };
                case 3 -> new int[] { 1 };
                case 4 -> new int[] { 1 };
                case 5 -> new int[] { 1 };
                case 6 -> new int[] { 49 };
                case 7 -> new int[] { 49 };
                case 8 -> new int[] { 49 };
                case 9 -> new int[] { 49 };
                case 10 -> new int[] { 49 };
                case 11 -> new int[] { 49 };
                case 12 -> new int[] { 49 };
                case 13 -> new int[] { 49 };
                case 14 -> new int[] { 49 };
                case 15 -> new int[] { 49 };
                case 16 -> new int[] { 49 };
                case 17 -> new int[] { 49 };
                case 18 -> new int[] { 49 };
                case 19 -> new int[] { 49 };
                case 20 -> new int[] { 49 };
                case 21 -> new int[] { 1 };
                case 22 -> new int[] { 1 };
                case 23 -> new int[] { 1 };
                case 24 -> new int[] { 1 };
                case 25 -> new int[] { 49 };
                case 26 -> new int[] { 49 };
                case 27 -> new int[] { 49 };
                case 28 -> new int[] { 49 };
                case 29 -> new int[] { 49 };
                case 30 -> new int[] { 1 };
                case 31 -> new int[] { 1 };
                case 32 -> new int[] { 1 };
                case 33 -> new int[] { 1 };
                case 34 -> new int[] { 49 };
                case 35 -> new int[] { 49 };
                case 36 -> new int[] { 49 };
                case 37 -> new int[] { 49 };
                case 38 -> new int[] { 49 };
                case 39 -> new int[] { 49 };
                case 40 -> new int[] { 5016 };
                case 41 -> new int[] { 5016 };
                case 4510 -> new int[] { 4509 };
                case 4511 -> new int[] { 4509 };
                case 4512 -> new int[] { 4509 };
                case 4513 -> new int[] { 4509 };
                case 4514 -> new int[] { 4509 };
                case 4515 -> new int[] { 4509 };
                case 4516 -> new int[] { 4509 };
                case 4517 -> new int[] { 4509 };
                case 4518 -> new int[] { 4509 };
                case 4519 -> new int[] { 4509 };
                case 4520 -> new int[] { 4509 };
                case 4521 -> new int[] { 4509 };
                case 4522 -> new int[] { 4509 };
                case 4523 -> new int[] { 4509 };
                case 4524 -> new int[] { 4509 };
                case 4525 -> new int[] { 4509 };
                case 4526 -> new int[] { 4509 };
                case 4527 -> new int[] { 4509 };
                case 4528 -> new int[] { 4509 };
                case 4529 -> new int[] { 4509 };
                case 4530 -> new int[] { 4509 };
                case 4531 -> new int[] { 4509 };
                case 4532 -> new int[] { 4509 };
                case 4533 -> new int[] { 4509 };
                case 4534 -> new int[] { 4509 };
                case 4535 -> new int[] { 4509 };
                case 4536 -> new int[] { 4509 };
                default -> EMPTY_CAPABILITIES;
            };
            case "FPDenormMode" -> switch (value) {
                case 0 -> new int[] { 5821 };
                case 1 -> new int[] { 5821 };
                default -> EMPTY_CAPABILITIES;
            };
            case "QuantizationModes" -> switch (value) {
                case 0 -> new int[] { 5922 };
                case 1 -> new int[] { 5922 };
                case 2 -> new int[] { 5922 };
                case 3 -> new int[] { 5922 };
                case 4 -> new int[] { 5922 };
                case 5 -> new int[] { 5922 };
                case 6 -> new int[] { 5922 };
                case 7 -> new int[] { 5922 };
                default -> EMPTY_CAPABILITIES;
            };
            case "FPOperationMode" -> switch (value) {
                case 0 -> new int[] { 5821 };
                case 1 -> new int[] { 5821 };
                default -> EMPTY_CAPABILITIES;
            };
            case "OverflowModes" -> switch (value) {
                case 0 -> new int[] { 5922 };
                case 1 -> new int[] { 5922 };
                case 2 -> new int[] { 5922 };
                case 3 -> new int[] { 5922 };
                default -> EMPTY_CAPABILITIES;
            };
            case "LinkageType" -> switch (value) {
                case 0 -> new int[] { 5 };
                case 1 -> new int[] { 5 };
                case 2 -> new int[] { 5 };
                case 3 -> new int[] { 5181 };
                default -> EMPTY_CAPABILITIES;
            };
            case "AccessQualifier" -> switch (value) {
                case 0 -> new int[] { 6 };
                case 1 -> new int[] { 6 };
                case 2 -> new int[] { 6 };
                default -> EMPTY_CAPABILITIES;
            };
            case "HostAccessQualifier" -> switch (value) {
                case 0 -> new int[] { 6187 };
                case 1 -> new int[] { 6187 };
                case 2 -> new int[] { 6187 };
                case 3 -> new int[] { 6187 };
                default -> EMPTY_CAPABILITIES;
            };
            case "FunctionParameterAttribute" -> switch (value) {
                case 0 -> new int[] { 6 };
                case 1 -> new int[] { 6 };
                case 2 -> new int[] { 6 };
                case 3 -> new int[] { 6 };
                case 4 -> new int[] { 6 };
                case 5 -> new int[] { 6 };
                case 6 -> new int[] { 6 };
                case 7 -> new int[] { 6 };
                case 5940 -> new int[] { 5939 };
                default -> EMPTY_CAPABILITIES;
            };
            case "Decoration" -> switch (value) {
                case 0 -> new int[] { 1 };
                case 1 -> new int[] { 1, 6 };
                case 2 -> new int[] { 1 };
                case 3 -> new int[] { 1 };
                case 4 -> new int[] { 0 };
                case 5 -> new int[] { 0 };
                case 6 -> new int[] { 1 };
                case 7 -> new int[] { 0 };
                case 8 -> new int[] { 1 };
                case 9 -> new int[] { 1 };
                case 10 -> new int[] { 6 };
                case 13 -> new int[] { 1 };
                case 14 -> new int[] { 1 };
                case 15 -> new int[] { 3 };
                case 16 -> new int[] { 1 };
                case 17 -> new int[] { 35 };
                case 18 -> new int[] { 1 };
                case 22 -> new int[] { 6 };
                case 26 -> new int[] { 1, 71 };
                case 27 -> new int[] { 1, 71 };
                case 28 -> new int[] { 6 };
                case 29 -> new int[] { 54 };
                case 30 -> new int[] { 1 };
                case 31 -> new int[] { 1 };
                case 32 -> new int[] { 1 };
                case 33 -> new int[] { 1 };
                case 34 -> new int[] { 1 };
                case 35 -> new int[] { 1 };
                case 36 -> new int[] { 53 };
                case 37 -> new int[] { 53 };
                case 38 -> new int[] { 6 };
                case 40 -> new int[] { 6, 6029 };
                case 41 -> new int[] { 5 };
                case 42 -> new int[] { 1 };
                case 43 -> new int[] { 40 };
                case 44 -> new int[] { 6 };
                case 45 -> new int[] { 4 };
                case 46 -> new int[] { 6 };
                case 47 -> new int[] { 4 };
                case 4216 -> new int[] { 4212 };
                case 5019 -> new int[] { 5067 };
                case 5020 -> new int[] { 5067 };
                case 5078 -> new int[] { 5067 };
                case 5091 -> new int[] { 5067 };
                case 5098 -> new int[] { 5067 };
                case 5099 -> new int[] { 5067 };
                case 5100 -> new int[] { 5067 };
                case 5105 -> new int[] { 5067 };
                case 5124 -> new int[] { 5128 };
                case 5125 -> new int[] { 5128 };
                case 5145 -> new int[] { 5146 };
                case 5248 -> new int[] { 5249 };
                case 5250 -> new int[] { 5251 };
                case 5252 -> new int[] { 5255 };
                case 5256 -> new int[] { 5259 };
                case 5271 -> new int[] { 5266, 5283 };
                case 5272 -> new int[] { 5266 };
                case 5273 -> new int[] { 5266 };
                case 5285 -> new int[] { 5284 };
                case 5300 -> new int[] { 5301 };
                case 5355 -> new int[] { 5347 };
                case 5356 -> new int[] { 5347 };
                case 5358 -> new int[] { 5423 };
                case 5386 -> new int[] { 5383 };
                case 5389 -> new int[] { 5388 };
                case 5397 -> new int[] { 5423 };
                case 5398 -> new int[] { 5390 };
                case 5399 -> new int[] { 5390 };
                case 5400 -> new int[] { 5390 };
                case 5401 -> new int[] { 5390 };
                case 5440 -> new int[] { 5429 };
                case 5599 -> new int[] { 5617 };
                case 5602 -> new int[] { 5604 };
                case 5607 -> new int[] { 5606 };
                case 5608 -> new int[] { 5606 };
                case 5624 -> new int[] { 5617 };
                case 5625 -> new int[] { 5617 };
                case 5626 -> new int[] { 5617 };
                case 5627 -> new int[] { 5617 };
                case 5628 -> new int[] { 5617 };
                case 5822 -> new int[] { 5821 };
                case 5823 -> new int[] { 5821 };
                case 5825 -> new int[] { 5824 };
                case 5826 -> new int[] { 5824 };
                case 5827 -> new int[] { 5824 };
                case 5828 -> new int[] { 5824 };
                case 5829 -> new int[] { 5824 };
                case 5830 -> new int[] { 5824 };
                case 5831 -> new int[] { 5824 };
                case 5832 -> new int[] { 5824 };
                case 5833 -> new int[] { 5824 };
                case 5834 -> new int[] { 5824 };
                case 5835 -> new int[] { 5824 };
                case 5836 -> new int[] { 5824 };
                case 5883 -> new int[] { 5824 };
                case 5884 -> new int[] { 5824 };
                case 5885 -> new int[] { 5824 };
                case 5899 -> new int[] { 5898 };
                case 5900 -> new int[] { 5898 };
                case 5901 -> new int[] { 5898 };
                case 5902 -> new int[] { 5898 };
                case 5905 -> new int[] { 5904 };
                case 5907 -> new int[] { 5906 };
                case 5909 -> new int[] { 5908 };
                case 5914 -> new int[] { 5910 };
                case 5915 -> new int[] { 5910 };
                case 5917 -> new int[] { 5916 };
                case 5918 -> new int[] { 5916 };
                case 5919 -> new int[] { 5916 };
                case 5921 -> new int[] { 5920 };
                case 5944 -> new int[] { 5943 };
                case 6080 -> new int[] { 5821 };
                case 6085 -> new int[] { 5617 };
                case 6087 -> new int[] { 5617 };
                case 6140 -> new int[] { 5617 };
                case 6151 -> new int[] { 6150 };
                case 6170 -> new int[] { 6169 };
                case 6172 -> new int[] { 6171 };
                case 6173 -> new int[] { 6171 };
                case 6175 -> new int[] { 6174 };
                case 6176 -> new int[] { 6174 };
                case 6177 -> new int[] { 6174 };
                case 6178 -> new int[] { 6174 };
                case 6179 -> new int[] { 6174 };
                case 6180 -> new int[] { 6174 };
                case 6181 -> new int[] { 6174 };
                case 6182 -> new int[] { 6174 };
                case 6183 -> new int[] { 6174 };
                case 6188 -> new int[] { 6187 };
                case 6190 -> new int[] { 6189 };
                case 6191 -> new int[] { 6189 };
                case 6247 -> new int[] { 6245 };
                case 6442 -> new int[] { 6441 };
                case 6443 -> new int[] { 6441 };
                case 7040 -> new int[] { 7041 };
                default -> EMPTY_CAPABILITIES;
            };
            case "BuiltIn" -> switch (value) {
                case 0 -> new int[] { 1 };
                case 1 -> new int[] { 1 };
                case 3 -> new int[] { 32 };
                case 4 -> new int[] { 33 };
                case 5 -> new int[] { 1 };
                case 6 -> new int[] { 1 };
                case 7 -> new int[] { 2, 3, 5340, 4479, 5266, 5283 };
                case 8 -> new int[] { 2, 3 };
                case 9 -> new int[] { 2, 69, 5254, 5266, 5283 };
                case 10 -> new int[] { 57, 70, 5254, 5266, 5283 };
                case 11 -> new int[] { 3 };
                case 12 -> new int[] { 3 };
                case 13 -> new int[] { 3 };
                case 14 -> new int[] { 3 };
                case 15 -> new int[] { 1 };
                case 16 -> new int[] { 1 };
                case 17 -> new int[] { 1 };
                case 18 -> new int[] { 35 };
                case 19 -> new int[] { 35 };
                case 20 -> new int[] { 1 };
                case 22 -> new int[] { 1 };
                case 23 -> new int[] { 1 };
                case 30 -> new int[] { 6 };
                case 31 -> new int[] { 6 };
                case 32 -> new int[] { 6 };
                case 33 -> new int[] { 6 };
                case 34 -> new int[] { 6 };
                case 36 -> new int[] { 6, 61, 4423 };
                case 37 -> new int[] { 6 };
                case 38 -> new int[] { 6, 61 };
                case 39 -> new int[] { 6 };
                case 40 -> new int[] { 6, 61 };
                case 41 -> new int[] { 6, 61, 4423 };
                case 42 -> new int[] { 1 };
                case 43 -> new int[] { 1 };
                case 4160 -> new int[] { 4165 };
                case 4161 -> new int[] { 4165 };
                case 4162 -> new int[] { 4165 };
                case 4163 -> new int[] { 4165 };
                case 4164 -> new int[] { 4165 };
                case 4416 -> new int[] { 4423, 64 };
                case 4417 -> new int[] { 4423, 64 };
                case 4418 -> new int[] { 4423, 64 };
                case 4419 -> new int[] { 4423, 64 };
                case 4420 -> new int[] { 4423, 64 };
                case 4424 -> new int[] { 4427 };
                case 4425 -> new int[] { 4427 };
                case 4426 -> new int[] { 4427, 5266, 5283 };
                case 4432 -> new int[] { 4422 };
                case 4438 -> new int[] { 4437 };
                case 4440 -> new int[] { 4439 };
                case 4444 -> new int[] { 4422 };
                case 4492 -> new int[] { 4495 };
                case 4493 -> new int[] { 4495 };
                case 4494 -> new int[] { 4495 };
                case 5014 -> new int[] { 5013 };
                case 5021 -> new int[] { 5067 };
                case 5073 -> new int[] { 5067 };
                case 5122 -> new int[] { 5128 };
                case 5123 -> new int[] { 5128 };
                case 5190 -> new int[] { 5191 };
                case 5253 -> new int[] { 5255, 5266 };
                case 5257 -> new int[] { 5259 };
                case 5258 -> new int[] { 5259 };
                case 5261 -> new int[] { 5260, 5266 };
                case 5262 -> new int[] { 5260, 5266 };
                case 5264 -> new int[] { 5265 };
                case 5274 -> new int[] { 5266 };
                case 5275 -> new int[] { 5266 };
                case 5276 -> new int[] { 5266 };
                case 5277 -> new int[] { 5266 };
                case 5278 -> new int[] { 5266 };
                case 5279 -> new int[] { 5266 };
                case 5280 -> new int[] { 5266 };
                case 5281 -> new int[] { 5266 };
                case 5286 -> new int[] { 5284 };
                case 5287 -> new int[] { 5284 };
                case 5292 -> new int[] { 5291 };
                case 5293 -> new int[] { 5291 };
                case 5294 -> new int[] { 5283 };
                case 5295 -> new int[] { 5283 };
                case 5296 -> new int[] { 5283 };
                case 5299 -> new int[] { 5283 };
                case 5319 -> new int[] { 5340, 4479 };
                case 5320 -> new int[] { 5340, 4479 };
                case 5321 -> new int[] { 5340, 4479 };
                case 5322 -> new int[] { 5340, 4479 };
                case 5323 -> new int[] { 5340, 4479 };
                case 5324 -> new int[] { 5340, 4479 };
                case 5325 -> new int[] { 5340, 4479 };
                case 5326 -> new int[] { 5340, 4479 };
                case 5327 -> new int[] { 5340, 4479 };
                case 5330 -> new int[] { 5340, 4479 };
                case 5331 -> new int[] { 5340, 4479 };
                case 5332 -> new int[] { 5340 };
                case 5333 -> new int[] { 5340, 4479 };
                case 5334 -> new int[] { 5341 };
                case 5335 -> new int[] { 5336 };
                case 5337 -> new int[] { 5409 };
                case 5344 -> new int[] { 5409 };
                case 5351 -> new int[] { 5340, 4479 };
                case 5352 -> new int[] { 4479 };
                case 5359 -> new int[] { 5418 };
                case 5360 -> new int[] { 5419 };
                case 5361 -> new int[] { 5418 };
                case 5374 -> new int[] { 5373 };
                case 5375 -> new int[] { 5373 };
                case 5376 -> new int[] { 5373 };
                case 5377 -> new int[] { 5373 };
                case 5396 -> new int[] { 5419 };
                case 5405 -> new int[] { 5409 };
                case 5406 -> new int[] { 5409 };
                case 5420 -> new int[] { 5418 };
                case 5421 -> new int[] { 5419 };
                case 5436 -> new int[] { 5437 };
                case 6021 -> new int[] { 6020 };
                case 6186 -> new int[] { 6185 };
                default -> EMPTY_CAPABILITIES;
            };
            case "Scope" -> switch (value) {
                case 5 -> new int[] { 5345 };
                case 6 -> new int[] { 4479 };
                default -> EMPTY_CAPABILITIES;
            };
            case "GroupOperation" -> switch (value) {
                case 0 -> new int[] { 6, 63, 64 };
                case 1 -> new int[] { 6, 63, 64 };
                case 2 -> new int[] { 6, 63, 64 };
                case 3 -> new int[] { 67 };
                case 6 -> new int[] { 5297 };
                case 7 -> new int[] { 5297 };
                case 8 -> new int[] { 5297 };
                default -> EMPTY_CAPABILITIES;
            };
            case "KernelEnqueueFlags" -> switch (value) {
                case 0 -> new int[] { 6 };
                case 1 -> new int[] { 6 };
                case 2 -> new int[] { 6 };
                default -> EMPTY_CAPABILITIES;
            };
            case "RayQueryIntersection" -> switch (value) {
                case 0 -> new int[] { 4472 };
                case 1 -> new int[] { 4472 };
                default -> EMPTY_CAPABILITIES;
            };
            case "RayQueryCommittedIntersectionType" -> switch (value) {
                case 0 -> new int[] { 4472 };
                case 1 -> new int[] { 4472 };
                case 2 -> new int[] { 4472 };
                default -> EMPTY_CAPABILITIES;
            };
            case "RayQueryCandidateIntersectionType" -> switch (value) {
                case 0 -> new int[] { 4472 };
                case 1 -> new int[] { 4472 };
                default -> EMPTY_CAPABILITIES;
            };
            case "CooperativeMatrixLayout" -> switch (value) {
                case 4202 -> new int[] { 4201 };
                case 4203 -> new int[] { 4201 };
                default -> EMPTY_CAPABILITIES;
            };
            case "TensorAddressingOperands" -> switch (value) {
                case 1 -> new int[] { 5433 };
                case 2 -> new int[] { 5434 };
                case 4 -> new int[] { 5447 };
                default -> EMPTY_CAPABILITIES;
            };
            case "InitializationModeQualifier" -> switch (value) {
                case 0 -> new int[] { 6189 };
                case 1 -> new int[] { 6189 };
                default -> EMPTY_CAPABILITIES;
            };
            case "LoadCacheControl" -> switch (value) {
                case 0 -> new int[] { 6441 };
                case 1 -> new int[] { 6441 };
                case 2 -> new int[] { 6441 };
                case 3 -> new int[] { 6441 };
                case 4 -> new int[] { 6441 };
                default -> EMPTY_CAPABILITIES;
            };
            case "StoreCacheControl" -> switch (value) {
                case 0 -> new int[] { 6441 };
                case 1 -> new int[] { 6441 };
                case 2 -> new int[] { 6441 };
                case 3 -> new int[] { 6441 };
                default -> EMPTY_CAPABILITIES;
            };
            case "NamedMaximumNumberOfRegisters" -> switch (value) {
                case 0 -> new int[] { 6460 };
                default -> EMPTY_CAPABILITIES;
            };
            case "MatrixMultiplyAccumulateOperands" -> switch (value) {
                case 16384 -> new int[] { 6209 };
                case 32768 -> new int[] { 6209 };
                case 65536 -> new int[] { 6209 };
                case 131072 -> new int[] { 6209 };
                case 262144 -> new int[] { 6210 };
                case 524288 -> new int[] { 6210 };
                default -> EMPTY_CAPABILITIES;
            };
            case "FPEncoding" -> switch (value) {
                case 0 -> new int[] { 5116 };
                case 4214 -> new int[] { 4212 };
                case 4215 -> new int[] { 4212 };
                case 4223 -> new int[] { 4228 };
                case 4224 -> new int[] { 4228 };
                case 4225 -> new int[] { 4229 };
                case 4226 -> new int[] { 4230 };
                case 4227 -> new int[] { 4231 };
                default -> EMPTY_CAPABILITIES;
            };
            case "TensorOperands" -> switch (value) {
                case 0 -> new int[] { 4174 };
                case 1 -> new int[] { 4174 };
                case 2 -> new int[] { 4174 };
                case 4 -> new int[] { 4174 };
                case 8 -> new int[] { 4174 };
                case 16 -> new int[] { 4174 };
                default -> EMPTY_CAPABILITIES;
            };
            default -> EMPTY_CAPABILITIES;
        };
    }

    static String category(String kind) {
        return switch (kind) {
            case "ImageOperands" -> "BitEnum";
            case "FPFastMathMode" -> "BitEnum";
            case "SelectionControl" -> "BitEnum";
            case "LoopControl" -> "BitEnum";
            case "FunctionControl" -> "BitEnum";
            case "MemorySemantics" -> "BitEnum";
            case "MemoryAccess" -> "BitEnum";
            case "KernelProfilingInfo" -> "BitEnum";
            case "RayFlags" -> "BitEnum";
            case "FragmentShadingRate" -> "BitEnum";
            case "RawAccessChainOperands" -> "BitEnum";
            case "SourceLanguage" -> "ValueEnum";
            case "ExecutionModel" -> "ValueEnum";
            case "AddressingModel" -> "ValueEnum";
            case "MemoryModel" -> "ValueEnum";
            case "ExecutionMode" -> "ValueEnum";
            case "StorageClass" -> "ValueEnum";
            case "Dim" -> "ValueEnum";
            case "SamplerAddressingMode" -> "ValueEnum";
            case "SamplerFilterMode" -> "ValueEnum";
            case "ImageFormat" -> "ValueEnum";
            case "ImageChannelOrder" -> "ValueEnum";
            case "ImageChannelDataType" -> "ValueEnum";
            case "FPRoundingMode" -> "ValueEnum";
            case "FPDenormMode" -> "ValueEnum";
            case "QuantizationModes" -> "ValueEnum";
            case "FPOperationMode" -> "ValueEnum";
            case "OverflowModes" -> "ValueEnum";
            case "LinkageType" -> "ValueEnum";
            case "AccessQualifier" -> "ValueEnum";
            case "HostAccessQualifier" -> "ValueEnum";
            case "FunctionParameterAttribute" -> "ValueEnum";
            case "Decoration" -> "ValueEnum";
            case "BuiltIn" -> "ValueEnum";
            case "Scope" -> "ValueEnum";
            case "GroupOperation" -> "ValueEnum";
            case "KernelEnqueueFlags" -> "ValueEnum";
            case "Capability" -> "ValueEnum";
            case "RayQueryIntersection" -> "ValueEnum";
            case "RayQueryCommittedIntersectionType" -> "ValueEnum";
            case "RayQueryCandidateIntersectionType" -> "ValueEnum";
            case "PackedVectorFormat" -> "ValueEnum";
            case "CooperativeMatrixOperands" -> "BitEnum";
            case "CooperativeMatrixLayout" -> "ValueEnum";
            case "CooperativeMatrixUse" -> "ValueEnum";
            case "CooperativeMatrixReduce" -> "BitEnum";
            case "TensorClampMode" -> "ValueEnum";
            case "TensorAddressingOperands" -> "BitEnum";
            case "InitializationModeQualifier" -> "ValueEnum";
            case "LoadCacheControl" -> "ValueEnum";
            case "StoreCacheControl" -> "ValueEnum";
            case "NamedMaximumNumberOfRegisters" -> "ValueEnum";
            case "MatrixMultiplyAccumulateOperands" -> "BitEnum";
            case "FPEncoding" -> "ValueEnum";
            case "CooperativeVectorMatrixLayout" -> "ValueEnum";
            case "ComponentType" -> "ValueEnum";
            case "GatherModes" -> "ValueEnum";
            case "AccessShape" -> "ValueEnum";
            case "IdResultType" -> "Id";
            case "IdResult" -> "Id";
            case "IdMemorySemantics" -> "Id";
            case "IdScope" -> "Id";
            case "IdRef" -> "Id";
            case "LiteralInteger" -> "Literal";
            case "LiteralString" -> "Literal";
            case "LiteralFloat" -> "Literal";
            case "LiteralContextDependentNumber" -> "Literal";
            case "LiteralExtInstInteger" -> "Literal";
            case "LiteralSpecConstantOpInteger" -> "Literal";
            case "PairLiteralIntegerIdRef" -> "Composite";
            case "PairIdRefLiteralInteger" -> "Composite";
            case "PairIdRefIdRef" -> "Composite";
            case "TensorOperands" -> "BitEnum";
            default -> null;
        };
    }

    static String[] composite(String kind) {
        return switch (kind) {
            case "PairLiteralIntegerIdRef" -> new String[] { "LiteralInteger", "IdRef" };
            case "PairIdRefLiteralInteger" -> new String[] { "IdRef", "LiteralInteger" };
            case "PairIdRefIdRef" -> new String[] { "IdRef", "IdRef" };
            default -> null;
        };
    }

    /** Returns enumerant parameters, or null when the value is unknown. */
    static String[] parameters(String kind, int value) {
        return switch (kind) {
            case "SourceLanguage" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                case 4 -> EMPTY;
                case 5 -> EMPTY;
                case 6 -> EMPTY;
                case 7 -> EMPTY;
                case 8 -> EMPTY;
                case 9 -> EMPTY;
                case 10 -> EMPTY;
                case 11 -> EMPTY;
                case 12 -> EMPTY;
                case 13 -> EMPTY;
                case 14 -> EMPTY;
                case 15 -> EMPTY;
                default -> null;
            };
            case "ExecutionModel" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                case 4 -> EMPTY;
                case 5 -> EMPTY;
                case 6 -> EMPTY;
                case 5267 -> EMPTY;
                case 5268 -> EMPTY;
                case 5313 -> EMPTY;
                case 5314 -> EMPTY;
                case 5315 -> EMPTY;
                case 5316 -> EMPTY;
                case 5317 -> EMPTY;
                case 5318 -> EMPTY;
                case 5364 -> EMPTY;
                case 5365 -> EMPTY;
                default -> null;
            };
            case "AddressingModel" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 5348 -> EMPTY;
                default -> null;
            };
            case "MemoryModel" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                default -> null;
            };
            case "ExecutionMode" -> switch (value) {
                case 0 -> new String[] { "LiteralInteger" };
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                case 4 -> EMPTY;
                case 5 -> EMPTY;
                case 6 -> EMPTY;
                case 7 -> EMPTY;
                case 8 -> EMPTY;
                case 9 -> EMPTY;
                case 10 -> EMPTY;
                case 11 -> EMPTY;
                case 12 -> EMPTY;
                case 14 -> EMPTY;
                case 15 -> EMPTY;
                case 16 -> EMPTY;
                case 17 -> new String[] { "LiteralInteger", "LiteralInteger", "LiteralInteger" };
                case 18 -> new String[] { "LiteralInteger", "LiteralInteger", "LiteralInteger" };
                case 19 -> EMPTY;
                case 20 -> EMPTY;
                case 21 -> EMPTY;
                case 22 -> EMPTY;
                case 23 -> EMPTY;
                case 24 -> EMPTY;
                case 25 -> EMPTY;
                case 26 -> new String[] { "LiteralInteger" };
                case 27 -> EMPTY;
                case 28 -> EMPTY;
                case 29 -> EMPTY;
                case 30 -> new String[] { "LiteralInteger" };
                case 31 -> EMPTY;
                case 33 -> EMPTY;
                case 34 -> EMPTY;
                case 35 -> new String[] { "LiteralInteger" };
                case 36 -> new String[] { "LiteralInteger" };
                case 37 -> new String[] { "IdRef" };
                case 38 -> new String[] { "IdRef", "IdRef", "IdRef" };
                case 39 -> new String[] { "IdRef", "IdRef", "IdRef" };
                case 4169 -> EMPTY;
                case 4170 -> EMPTY;
                case 4171 -> EMPTY;
                case 4421 -> EMPTY;
                case 4446 -> EMPTY;
                case 4459 -> new String[] { "LiteralInteger" };
                case 4460 -> new String[] { "LiteralInteger" };
                case 4461 -> new String[] { "LiteralInteger" };
                case 4462 -> new String[] { "LiteralInteger" };
                case 4463 -> new String[] { "LiteralInteger" };
                case 4489 -> EMPTY;
                case 4490 -> new String[] { "LiteralInteger", "LiteralInteger", "LiteralInteger" };
                case 4507 -> EMPTY;
                case 4508 -> EMPTY;
                case 5017 -> EMPTY;
                case 5027 -> EMPTY;
                case 5069 -> EMPTY;
                case 5070 -> new String[] { "IdRef" };
                case 5071 -> new String[] { "IdRef" };
                case 5072 -> new String[] { "IdRef", "IdRef", "IdRef" };
                case 5073 -> new String[] { "IdRef" };
                case 5077 -> new String[] { "IdRef", "IdRef", "IdRef" };
                case 5079 -> EMPTY;
                case 5080 -> EMPTY;
                case 5081 -> EMPTY;
                case 5082 -> EMPTY;
                case 5083 -> EMPTY;
                case 5084 -> EMPTY;
                case 5088 -> EMPTY;
                case 5089 -> EMPTY;
                case 5102 -> new String[] { "IdRef", "IdRef" };
                case 5157 -> EMPTY;
                case 5269 -> EMPTY;
                case 5270 -> new String[] { "LiteralInteger" };
                case 5289 -> EMPTY;
                case 5290 -> EMPTY;
                case 5298 -> EMPTY;
                case 5366 -> EMPTY;
                case 5367 -> EMPTY;
                case 5368 -> EMPTY;
                case 5369 -> EMPTY;
                case 5370 -> EMPTY;
                case 5371 -> EMPTY;
                case 5427 -> EMPTY;
                case 5452 -> EMPTY;
                case 5618 -> new String[] { "LiteralInteger" };
                case 5620 -> new String[] { "LiteralInteger" };
                case 5621 -> new String[] { "LiteralInteger" };
                case 5622 -> new String[] { "LiteralInteger" };
                case 5623 -> new String[] { "LiteralInteger" };
                case 5893 -> new String[] { "LiteralInteger", "LiteralInteger", "LiteralInteger" };
                case 5894 -> new String[] { "LiteralInteger" };
                case 5895 -> EMPTY;
                case 5896 -> new String[] { "LiteralInteger" };
                case 5903 -> new String[] { "LiteralInteger" };
                case 6023 -> EMPTY;
                case 6028 -> new String[] { "IdRef", "IdRef" };
                case 6031 -> new String[] { "IdRef" };
                case 6154 -> new String[] { "LiteralInteger" };
                case 6160 -> new String[] { "LiteralInteger" };
                case 6417 -> new String[] { "LiteralInteger" };
                case 6461 -> new String[] { "LiteralInteger" };
                case 6462 -> new String[] { "IdRef" };
                case 6463 -> new String[] { "NamedMaximumNumberOfRegisters" };
                default -> null;
            };
            case "StorageClass" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                case 4 -> EMPTY;
                case 5 -> EMPTY;
                case 6 -> EMPTY;
                case 7 -> EMPTY;
                case 8 -> EMPTY;
                case 9 -> EMPTY;
                case 10 -> EMPTY;
                case 11 -> EMPTY;
                case 12 -> EMPTY;
                case 4172 -> EMPTY;
                case 4491 -> EMPTY;
                case 5068 -> EMPTY;
                case 5328 -> EMPTY;
                case 5329 -> EMPTY;
                case 5338 -> EMPTY;
                case 5339 -> EMPTY;
                case 5342 -> EMPTY;
                case 5343 -> EMPTY;
                case 5349 -> EMPTY;
                case 5385 -> EMPTY;
                case 5402 -> EMPTY;
                case 5411 -> EMPTY;
                case 5605 -> EMPTY;
                case 5936 -> EMPTY;
                case 5937 -> EMPTY;
                default -> null;
            };
            case "Dim" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                case 4 -> EMPTY;
                case 5 -> EMPTY;
                case 6 -> EMPTY;
                case 4173 -> EMPTY;
                default -> null;
            };
            case "SamplerAddressingMode" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                case 4 -> EMPTY;
                default -> null;
            };
            case "SamplerFilterMode" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                default -> null;
            };
            case "ImageFormat" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                case 4 -> EMPTY;
                case 5 -> EMPTY;
                case 6 -> EMPTY;
                case 7 -> EMPTY;
                case 8 -> EMPTY;
                case 9 -> EMPTY;
                case 10 -> EMPTY;
                case 11 -> EMPTY;
                case 12 -> EMPTY;
                case 13 -> EMPTY;
                case 14 -> EMPTY;
                case 15 -> EMPTY;
                case 16 -> EMPTY;
                case 17 -> EMPTY;
                case 18 -> EMPTY;
                case 19 -> EMPTY;
                case 20 -> EMPTY;
                case 21 -> EMPTY;
                case 22 -> EMPTY;
                case 23 -> EMPTY;
                case 24 -> EMPTY;
                case 25 -> EMPTY;
                case 26 -> EMPTY;
                case 27 -> EMPTY;
                case 28 -> EMPTY;
                case 29 -> EMPTY;
                case 30 -> EMPTY;
                case 31 -> EMPTY;
                case 32 -> EMPTY;
                case 33 -> EMPTY;
                case 34 -> EMPTY;
                case 35 -> EMPTY;
                case 36 -> EMPTY;
                case 37 -> EMPTY;
                case 38 -> EMPTY;
                case 39 -> EMPTY;
                case 40 -> EMPTY;
                case 41 -> EMPTY;
                case 4510 -> EMPTY;
                case 4511 -> EMPTY;
                case 4512 -> EMPTY;
                case 4513 -> EMPTY;
                case 4514 -> EMPTY;
                case 4515 -> EMPTY;
                case 4516 -> EMPTY;
                case 4517 -> EMPTY;
                case 4518 -> EMPTY;
                case 4519 -> EMPTY;
                case 4520 -> EMPTY;
                case 4521 -> EMPTY;
                case 4522 -> EMPTY;
                case 4523 -> EMPTY;
                case 4524 -> EMPTY;
                case 4525 -> EMPTY;
                case 4526 -> EMPTY;
                case 4527 -> EMPTY;
                case 4528 -> EMPTY;
                case 4529 -> EMPTY;
                case 4530 -> EMPTY;
                case 4531 -> EMPTY;
                case 4532 -> EMPTY;
                case 4533 -> EMPTY;
                case 4534 -> EMPTY;
                case 4535 -> EMPTY;
                case 4536 -> EMPTY;
                default -> null;
            };
            case "ImageChannelOrder" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                case 4 -> EMPTY;
                case 5 -> EMPTY;
                case 6 -> EMPTY;
                case 7 -> EMPTY;
                case 8 -> EMPTY;
                case 9 -> EMPTY;
                case 10 -> EMPTY;
                case 11 -> EMPTY;
                case 12 -> EMPTY;
                case 13 -> EMPTY;
                case 14 -> EMPTY;
                case 15 -> EMPTY;
                case 16 -> EMPTY;
                case 17 -> EMPTY;
                case 18 -> EMPTY;
                case 19 -> EMPTY;
                default -> null;
            };
            case "ImageChannelDataType" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                case 4 -> EMPTY;
                case 5 -> EMPTY;
                case 6 -> EMPTY;
                case 7 -> EMPTY;
                case 8 -> EMPTY;
                case 9 -> EMPTY;
                case 10 -> EMPTY;
                case 11 -> EMPTY;
                case 12 -> EMPTY;
                case 13 -> EMPTY;
                case 14 -> EMPTY;
                case 15 -> EMPTY;
                case 16 -> EMPTY;
                case 17 -> EMPTY;
                case 19 -> EMPTY;
                case 20 -> EMPTY;
                case 21 -> EMPTY;
                case 22 -> EMPTY;
                case 23 -> EMPTY;
                case 24 -> EMPTY;
                case 25 -> EMPTY;
                case 26 -> EMPTY;
                default -> null;
            };
            case "FPRoundingMode" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                default -> null;
            };
            case "FPDenormMode" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                default -> null;
            };
            case "QuantizationModes" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                case 4 -> EMPTY;
                case 5 -> EMPTY;
                case 6 -> EMPTY;
                case 7 -> EMPTY;
                default -> null;
            };
            case "FPOperationMode" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                default -> null;
            };
            case "OverflowModes" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                default -> null;
            };
            case "LinkageType" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                default -> null;
            };
            case "AccessQualifier" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                default -> null;
            };
            case "HostAccessQualifier" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                default -> null;
            };
            case "FunctionParameterAttribute" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                case 4 -> EMPTY;
                case 5 -> EMPTY;
                case 6 -> EMPTY;
                case 7 -> EMPTY;
                case 5940 -> EMPTY;
                default -> null;
            };
            case "Decoration" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> new String[] { "LiteralInteger" };
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                case 4 -> EMPTY;
                case 5 -> EMPTY;
                case 6 -> new String[] { "LiteralInteger" };
                case 7 -> new String[] { "LiteralInteger" };
                case 8 -> EMPTY;
                case 9 -> EMPTY;
                case 10 -> EMPTY;
                case 11 -> new String[] { "BuiltIn" };
                case 13 -> EMPTY;
                case 14 -> EMPTY;
                case 15 -> EMPTY;
                case 16 -> EMPTY;
                case 17 -> EMPTY;
                case 18 -> EMPTY;
                case 19 -> EMPTY;
                case 20 -> EMPTY;
                case 21 -> EMPTY;
                case 22 -> EMPTY;
                case 23 -> EMPTY;
                case 24 -> EMPTY;
                case 25 -> EMPTY;
                case 26 -> EMPTY;
                case 27 -> new String[] { "IdScope" };
                case 28 -> EMPTY;
                case 29 -> new String[] { "LiteralInteger" };
                case 30 -> new String[] { "LiteralInteger" };
                case 31 -> new String[] { "LiteralInteger" };
                case 32 -> new String[] { "LiteralInteger" };
                case 33 -> new String[] { "LiteralInteger" };
                case 34 -> new String[] { "LiteralInteger" };
                case 35 -> new String[] { "LiteralInteger" };
                case 36 -> new String[] { "LiteralInteger" };
                case 37 -> new String[] { "LiteralInteger" };
                case 38 -> new String[] { "FunctionParameterAttribute" };
                case 39 -> new String[] { "FPRoundingMode" };
                case 40 -> new String[] { "FPFastMathMode" };
                case 41 -> new String[] { "LiteralString", "LinkageType" };
                case 42 -> EMPTY;
                case 43 -> new String[] { "LiteralInteger" };
                case 44 -> new String[] { "LiteralInteger" };
                case 45 -> new String[] { "LiteralInteger" };
                case 46 -> new String[] { "IdRef" };
                case 47 -> new String[] { "IdRef" };
                case 4216 -> EMPTY;
                case 4469 -> EMPTY;
                case 4470 -> EMPTY;
                case 4487 -> EMPTY;
                case 4488 -> EMPTY;
                case 4499 -> EMPTY;
                case 4999 -> EMPTY;
                case 5019 -> new String[] { "IdRef" };
                case 5020 -> new String[] { "IdRef" };
                case 5078 -> EMPTY;
                case 5091 -> new String[] { "IdRef" };
                case 5098 -> new String[] { "IdRef" };
                case 5099 -> EMPTY;
                case 5100 -> new String[] { "IdRef" };
                case 5105 -> EMPTY;
                case 5124 -> new String[] { "IdRef" };
                case 5125 -> new String[] { "IdRef" };
                case 5145 -> EMPTY;
                case 5248 -> EMPTY;
                case 5250 -> EMPTY;
                case 5252 -> EMPTY;
                case 5256 -> new String[] { "LiteralInteger" };
                case 5271 -> EMPTY;
                case 5272 -> EMPTY;
                case 5273 -> EMPTY;
                case 5285 -> EMPTY;
                case 5300 -> EMPTY;
                case 5355 -> EMPTY;
                case 5356 -> EMPTY;
                case 5358 -> new String[] { "LiteralInteger" };
                case 5386 -> EMPTY;
                case 5389 -> EMPTY;
                case 5397 -> new String[] { "LiteralInteger" };
                case 5398 -> EMPTY;
                case 5399 -> EMPTY;
                case 5400 -> EMPTY;
                case 5401 -> EMPTY;
                case 5440 -> EMPTY;
                case 5599 -> new String[] { "LiteralInteger" };
                case 5602 -> EMPTY;
                case 5607 -> new String[] { "LiteralString" };
                case 5608 -> EMPTY;
                case 5624 -> EMPTY;
                case 5625 -> new String[] { "LiteralInteger" };
                case 5626 -> EMPTY;
                case 5627 -> EMPTY;
                case 5628 -> new String[] { "LiteralInteger" };
                case 5634 -> new String[] { "IdRef" };
                case 5635 -> new String[] { "LiteralString" };
                case 5636 -> new String[] { "LiteralString" };
                case 5822 -> new String[] { "LiteralInteger", "FPRoundingMode" };
                case 5823 -> new String[] { "LiteralInteger", "FPDenormMode" };
                case 5825 -> EMPTY;
                case 5826 -> new String[] { "LiteralString" };
                case 5827 -> new String[] { "LiteralInteger" };
                case 5828 -> new String[] { "LiteralInteger" };
                case 5829 -> new String[] { "LiteralInteger" };
                case 5830 -> EMPTY;
                case 5831 -> EMPTY;
                case 5832 -> new String[] { "LiteralInteger" };
                case 5833 -> EMPTY;
                case 5834 -> new String[] { "LiteralString", "LiteralString" };
                case 5835 -> new String[] { "LiteralInteger*" };
                case 5836 -> new String[] { "LiteralInteger" };
                case 5883 -> new String[] { "LiteralInteger" };
                case 5884 -> new String[] { "LiteralInteger" };
                case 5885 -> EMPTY;
                case 5899 -> EMPTY;
                case 5900 -> new String[] { "LiteralInteger" };
                case 5901 -> EMPTY;
                case 5902 -> new String[] { "LiteralInteger" };
                case 5905 -> EMPTY;
                case 5907 -> EMPTY;
                case 5909 -> new String[] { "LiteralInteger", "LiteralInteger" };
                case 5914 -> new String[] { "IdRef" };
                case 5915 -> new String[] { "IdRef" };
                case 5917 -> new String[] { "LiteralInteger" };
                case 5918 -> new String[] { "LiteralInteger" };
                case 5919 -> new String[] { "LiteralInteger" };
                case 5921 -> new String[] { "LiteralInteger" };
                case 5944 -> new String[] { "LiteralInteger" };
                case 6080 -> new String[] { "LiteralInteger", "FPOperationMode" };
                case 6085 -> EMPTY;
                case 6087 -> EMPTY;
                case 6140 -> EMPTY;
                case 6151 -> EMPTY;
                case 6170 -> new String[] { "LiteralFloat" };
                case 6172 -> new String[] { "LiteralInteger" };
                case 6173 -> new String[] { "LiteralInteger", "LiteralInteger", "LiteralInteger" };
                case 6175 -> EMPTY;
                case 6176 -> EMPTY;
                case 6177 -> new String[] { "LiteralInteger" };
                case 6178 -> new String[] { "LiteralInteger" };
                case 6179 -> new String[] { "LiteralInteger" };
                case 6180 -> new String[] { "AccessQualifier" };
                case 6181 -> new String[] { "LiteralInteger" };
                case 6182 -> new String[] { "LiteralInteger" };
                case 6183 -> EMPTY;
                case 6188 -> new String[] { "HostAccessQualifier", "LiteralString" };
                case 6190 -> new String[] { "InitializationModeQualifier" };
                case 6191 -> new String[] { "LiteralInteger" };
                case 6247 -> new String[] { "IdRef" };
                case 6442 -> new String[] { "LiteralInteger", "LoadCacheControl" };
                case 6443 -> new String[] { "LiteralInteger", "StoreCacheControl" };
                case 7040 -> new String[] { "LiteralInteger" };
                default -> null;
            };
            case "BuiltIn" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 3 -> EMPTY;
                case 4 -> EMPTY;
                case 5 -> EMPTY;
                case 6 -> EMPTY;
                case 7 -> EMPTY;
                case 8 -> EMPTY;
                case 9 -> EMPTY;
                case 10 -> EMPTY;
                case 11 -> EMPTY;
                case 12 -> EMPTY;
                case 13 -> EMPTY;
                case 14 -> EMPTY;
                case 15 -> EMPTY;
                case 16 -> EMPTY;
                case 17 -> EMPTY;
                case 18 -> EMPTY;
                case 19 -> EMPTY;
                case 20 -> EMPTY;
                case 22 -> EMPTY;
                case 23 -> EMPTY;
                case 24 -> EMPTY;
                case 25 -> EMPTY;
                case 26 -> EMPTY;
                case 27 -> EMPTY;
                case 28 -> EMPTY;
                case 29 -> EMPTY;
                case 30 -> EMPTY;
                case 31 -> EMPTY;
                case 32 -> EMPTY;
                case 33 -> EMPTY;
                case 34 -> EMPTY;
                case 36 -> EMPTY;
                case 37 -> EMPTY;
                case 38 -> EMPTY;
                case 39 -> EMPTY;
                case 40 -> EMPTY;
                case 41 -> EMPTY;
                case 42 -> EMPTY;
                case 43 -> EMPTY;
                case 4160 -> EMPTY;
                case 4161 -> EMPTY;
                case 4162 -> EMPTY;
                case 4163 -> EMPTY;
                case 4164 -> EMPTY;
                case 4416 -> EMPTY;
                case 4417 -> EMPTY;
                case 4418 -> EMPTY;
                case 4419 -> EMPTY;
                case 4420 -> EMPTY;
                case 4424 -> EMPTY;
                case 4425 -> EMPTY;
                case 4426 -> EMPTY;
                case 4432 -> EMPTY;
                case 4438 -> EMPTY;
                case 4440 -> EMPTY;
                case 4444 -> EMPTY;
                case 4492 -> EMPTY;
                case 4493 -> EMPTY;
                case 4494 -> EMPTY;
                case 4992 -> EMPTY;
                case 4993 -> EMPTY;
                case 4994 -> EMPTY;
                case 4995 -> EMPTY;
                case 4996 -> EMPTY;
                case 4997 -> EMPTY;
                case 4998 -> EMPTY;
                case 5014 -> EMPTY;
                case 5021 -> EMPTY;
                case 5073 -> EMPTY;
                case 5122 -> EMPTY;
                case 5123 -> EMPTY;
                case 5190 -> EMPTY;
                case 5253 -> EMPTY;
                case 5257 -> EMPTY;
                case 5258 -> EMPTY;
                case 5261 -> EMPTY;
                case 5262 -> EMPTY;
                case 5264 -> EMPTY;
                case 5274 -> EMPTY;
                case 5275 -> EMPTY;
                case 5276 -> EMPTY;
                case 5277 -> EMPTY;
                case 5278 -> EMPTY;
                case 5279 -> EMPTY;
                case 5280 -> EMPTY;
                case 5281 -> EMPTY;
                case 5286 -> EMPTY;
                case 5287 -> EMPTY;
                case 5292 -> EMPTY;
                case 5293 -> EMPTY;
                case 5294 -> EMPTY;
                case 5295 -> EMPTY;
                case 5296 -> EMPTY;
                case 5299 -> EMPTY;
                case 5319 -> EMPTY;
                case 5320 -> EMPTY;
                case 5321 -> EMPTY;
                case 5322 -> EMPTY;
                case 5323 -> EMPTY;
                case 5324 -> EMPTY;
                case 5325 -> EMPTY;
                case 5326 -> EMPTY;
                case 5327 -> EMPTY;
                case 5330 -> EMPTY;
                case 5331 -> EMPTY;
                case 5332 -> EMPTY;
                case 5333 -> EMPTY;
                case 5334 -> EMPTY;
                case 5335 -> EMPTY;
                case 5337 -> EMPTY;
                case 5344 -> EMPTY;
                case 5351 -> EMPTY;
                case 5352 -> EMPTY;
                case 5359 -> EMPTY;
                case 5360 -> EMPTY;
                case 5361 -> EMPTY;
                case 5374 -> EMPTY;
                case 5375 -> EMPTY;
                case 5376 -> EMPTY;
                case 5377 -> EMPTY;
                case 5396 -> EMPTY;
                case 5405 -> EMPTY;
                case 5406 -> EMPTY;
                case 5420 -> EMPTY;
                case 5421 -> EMPTY;
                case 5436 -> EMPTY;
                case 6021 -> EMPTY;
                case 6186 -> EMPTY;
                default -> null;
            };
            case "Scope" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                case 4 -> EMPTY;
                case 5 -> EMPTY;
                case 6 -> EMPTY;
                default -> null;
            };
            case "GroupOperation" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                case 6 -> EMPTY;
                case 7 -> EMPTY;
                case 8 -> EMPTY;
                default -> null;
            };
            case "KernelEnqueueFlags" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                default -> null;
            };
            case "Capability" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                case 4 -> EMPTY;
                case 5 -> EMPTY;
                case 6 -> EMPTY;
                case 7 -> EMPTY;
                case 8 -> EMPTY;
                case 9 -> EMPTY;
                case 10 -> EMPTY;
                case 11 -> EMPTY;
                case 12 -> EMPTY;
                case 13 -> EMPTY;
                case 14 -> EMPTY;
                case 15 -> EMPTY;
                case 17 -> EMPTY;
                case 18 -> EMPTY;
                case 19 -> EMPTY;
                case 20 -> EMPTY;
                case 21 -> EMPTY;
                case 22 -> EMPTY;
                case 23 -> EMPTY;
                case 24 -> EMPTY;
                case 25 -> EMPTY;
                case 27 -> EMPTY;
                case 28 -> EMPTY;
                case 29 -> EMPTY;
                case 30 -> EMPTY;
                case 31 -> EMPTY;
                case 32 -> EMPTY;
                case 33 -> EMPTY;
                case 34 -> EMPTY;
                case 35 -> EMPTY;
                case 36 -> EMPTY;
                case 37 -> EMPTY;
                case 38 -> EMPTY;
                case 39 -> EMPTY;
                case 40 -> EMPTY;
                case 41 -> EMPTY;
                case 42 -> EMPTY;
                case 43 -> EMPTY;
                case 44 -> EMPTY;
                case 45 -> EMPTY;
                case 46 -> EMPTY;
                case 47 -> EMPTY;
                case 48 -> EMPTY;
                case 49 -> EMPTY;
                case 50 -> EMPTY;
                case 51 -> EMPTY;
                case 52 -> EMPTY;
                case 53 -> EMPTY;
                case 54 -> EMPTY;
                case 55 -> EMPTY;
                case 56 -> EMPTY;
                case 57 -> EMPTY;
                case 58 -> EMPTY;
                case 59 -> EMPTY;
                case 60 -> EMPTY;
                case 61 -> EMPTY;
                case 62 -> EMPTY;
                case 63 -> EMPTY;
                case 64 -> EMPTY;
                case 65 -> EMPTY;
                case 66 -> EMPTY;
                case 67 -> EMPTY;
                case 68 -> EMPTY;
                case 69 -> EMPTY;
                case 70 -> EMPTY;
                case 71 -> EMPTY;
                case 4165 -> EMPTY;
                case 4166 -> EMPTY;
                case 4167 -> EMPTY;
                case 4168 -> EMPTY;
                case 4174 -> EMPTY;
                case 4175 -> EMPTY;
                case 4176 -> EMPTY;
                case 4191 -> EMPTY;
                case 4201 -> EMPTY;
                case 4212 -> EMPTY;
                case 4213 -> EMPTY;
                case 4228 -> EMPTY;
                case 4229 -> EMPTY;
                case 4230 -> EMPTY;
                case 4231 -> EMPTY;
                case 4232 -> EMPTY;
                case 4422 -> EMPTY;
                case 4423 -> EMPTY;
                case 4427 -> EMPTY;
                case 4428 -> EMPTY;
                case 4429 -> EMPTY;
                case 4430 -> EMPTY;
                case 4431 -> EMPTY;
                case 4433 -> EMPTY;
                case 4434 -> EMPTY;
                case 4435 -> EMPTY;
                case 4436 -> EMPTY;
                case 4437 -> EMPTY;
                case 4439 -> EMPTY;
                case 4441 -> EMPTY;
                case 4442 -> EMPTY;
                case 4445 -> EMPTY;
                case 4447 -> EMPTY;
                case 4448 -> EMPTY;
                case 4449 -> EMPTY;
                case 4450 -> EMPTY;
                case 4464 -> EMPTY;
                case 4465 -> EMPTY;
                case 4466 -> EMPTY;
                case 4467 -> EMPTY;
                case 4468 -> EMPTY;
                case 4471 -> EMPTY;
                case 4472 -> EMPTY;
                case 4473 -> EMPTY;
                case 4478 -> EMPTY;
                case 4479 -> EMPTY;
                case 4484 -> EMPTY;
                case 4485 -> EMPTY;
                case 4486 -> EMPTY;
                case 4495 -> EMPTY;
                case 4496 -> EMPTY;
                case 4498 -> EMPTY;
                case 4504 -> EMPTY;
                case 4506 -> EMPTY;
                case 4509 -> EMPTY;
                case 4539 -> EMPTY;
                case 4543 -> EMPTY;
                case 4544 -> EMPTY;
                case 5008 -> EMPTY;
                case 5009 -> EMPTY;
                case 5010 -> EMPTY;
                case 5013 -> EMPTY;
                case 5015 -> EMPTY;
                case 5016 -> EMPTY;
                case 5055 -> EMPTY;
                case 5067 -> EMPTY;
                case 5087 -> EMPTY;
                case 5112 -> EMPTY;
                case 5114 -> EMPTY;
                case 5116 -> EMPTY;
                case 5117 -> EMPTY;
                case 5118 -> EMPTY;
                case 5120 -> EMPTY;
                case 5128 -> EMPTY;
                case 5146 -> EMPTY;
                case 5156 -> EMPTY;
                case 5181 -> EMPTY;
                case 5191 -> EMPTY;
                case 5192 -> EMPTY;
                case 5249 -> EMPTY;
                case 5251 -> EMPTY;
                case 5254 -> EMPTY;
                case 5255 -> EMPTY;
                case 5259 -> EMPTY;
                case 5260 -> EMPTY;
                case 5265 -> EMPTY;
                case 5266 -> EMPTY;
                case 5282 -> EMPTY;
                case 5283 -> EMPTY;
                case 5284 -> EMPTY;
                case 5288 -> EMPTY;
                case 5291 -> EMPTY;
                case 5297 -> EMPTY;
                case 5301 -> EMPTY;
                case 5302 -> EMPTY;
                case 5303 -> EMPTY;
                case 5304 -> EMPTY;
                case 5305 -> EMPTY;
                case 5306 -> EMPTY;
                case 5307 -> EMPTY;
                case 5308 -> EMPTY;
                case 5309 -> EMPTY;
                case 5310 -> EMPTY;
                case 5311 -> EMPTY;
                case 5312 -> EMPTY;
                case 5336 -> EMPTY;
                case 5340 -> EMPTY;
                case 5341 -> EMPTY;
                case 5345 -> EMPTY;
                case 5346 -> EMPTY;
                case 5347 -> EMPTY;
                case 5350 -> EMPTY;
                case 5353 -> EMPTY;
                case 5357 -> EMPTY;
                case 5363 -> EMPTY;
                case 5372 -> EMPTY;
                case 5373 -> EMPTY;
                case 5378 -> EMPTY;
                case 5379 -> EMPTY;
                case 5380 -> EMPTY;
                case 5381 -> EMPTY;
                case 5383 -> EMPTY;
                case 5388 -> EMPTY;
                case 5390 -> EMPTY;
                case 5391 -> EMPTY;
                case 5394 -> EMPTY;
                case 5404 -> EMPTY;
                case 5409 -> EMPTY;
                case 5414 -> EMPTY;
                case 5418 -> EMPTY;
                case 5419 -> EMPTY;
                case 5423 -> EMPTY;
                case 5425 -> EMPTY;
                case 5426 -> EMPTY;
                case 5429 -> EMPTY;
                case 5430 -> EMPTY;
                case 5431 -> EMPTY;
                case 5432 -> EMPTY;
                case 5433 -> EMPTY;
                case 5434 -> EMPTY;
                case 5435 -> EMPTY;
                case 5437 -> EMPTY;
                case 5438 -> EMPTY;
                case 5439 -> EMPTY;
                case 5447 -> EMPTY;
                case 5453 -> EMPTY;
                case 5454 -> EMPTY;
                case 5455 -> EMPTY;
                case 5568 -> EMPTY;
                case 5569 -> EMPTY;
                case 5570 -> EMPTY;
                case 5579 -> EMPTY;
                case 5582 -> EMPTY;
                case 5583 -> EMPTY;
                case 5584 -> EMPTY;
                case 5603 -> EMPTY;
                case 5604 -> EMPTY;
                case 5606 -> EMPTY;
                case 5612 -> EMPTY;
                case 5613 -> EMPTY;
                case 5616 -> EMPTY;
                case 5617 -> EMPTY;
                case 5619 -> EMPTY;
                case 5629 -> EMPTY;
                case 5696 -> EMPTY;
                case 5697 -> EMPTY;
                case 5698 -> EMPTY;
                case 5817 -> EMPTY;
                case 5821 -> EMPTY;
                case 5824 -> EMPTY;
                case 5837 -> EMPTY;
                case 5844 -> EMPTY;
                case 5845 -> EMPTY;
                case 5886 -> EMPTY;
                case 5888 -> EMPTY;
                case 5892 -> EMPTY;
                case 5897 -> EMPTY;
                case 5898 -> EMPTY;
                case 5904 -> EMPTY;
                case 5906 -> EMPTY;
                case 5908 -> EMPTY;
                case 5910 -> EMPTY;
                case 5916 -> EMPTY;
                case 5920 -> EMPTY;
                case 5922 -> EMPTY;
                case 5935 -> EMPTY;
                case 5939 -> EMPTY;
                case 5943 -> EMPTY;
                case 5945 -> EMPTY;
                case 5948 -> EMPTY;
                case 6016 -> EMPTY;
                case 6017 -> EMPTY;
                case 6018 -> EMPTY;
                case 6019 -> EMPTY;
                case 6020 -> EMPTY;
                case 6022 -> EMPTY;
                case 6024 -> EMPTY;
                case 6025 -> EMPTY;
                case 6026 -> EMPTY;
                case 6029 -> EMPTY;
                case 6030 -> EMPTY;
                case 6032 -> EMPTY;
                case 6033 -> EMPTY;
                case 6034 -> EMPTY;
                case 6089 -> EMPTY;
                case 6094 -> EMPTY;
                case 6095 -> EMPTY;
                case 6114 -> EMPTY;
                case 6115 -> EMPTY;
                case 6141 -> EMPTY;
                case 6144 -> EMPTY;
                case 6150 -> EMPTY;
                case 6161 -> EMPTY;
                case 6162 -> EMPTY;
                case 6169 -> EMPTY;
                case 6171 -> EMPTY;
                case 6174 -> EMPTY;
                case 6185 -> EMPTY;
                case 6187 -> EMPTY;
                case 6189 -> EMPTY;
                case 6207 -> EMPTY;
                case 6209 -> EMPTY;
                case 6210 -> EMPTY;
                case 6215 -> EMPTY;
                case 6216 -> EMPTY;
                case 6220 -> EMPTY;
                case 6226 -> EMPTY;
                case 6228 -> EMPTY;
                case 6229 -> EMPTY;
                case 6230 -> EMPTY;
                case 6236 -> EMPTY;
                case 6241 -> EMPTY;
                case 6243 -> EMPTY;
                case 6245 -> EMPTY;
                case 6246 -> EMPTY;
                case 6255 -> EMPTY;
                case 6256 -> EMPTY;
                case 6257 -> EMPTY;
                case 6260 -> EMPTY;
                case 6261 -> EMPTY;
                case 6262 -> EMPTY;
                case 6265 -> EMPTY;
                case 6266 -> EMPTY;
                case 6400 -> EMPTY;
                case 6425 -> EMPTY;
                case 6427 -> EMPTY;
                case 6441 -> EMPTY;
                case 6460 -> EMPTY;
                case 6528 -> EMPTY;
                case 6912 -> EMPTY;
                case 6913 -> EMPTY;
                case 6914 -> EMPTY;
                case 6915 -> EMPTY;
                case 7041 -> EMPTY;
                default -> null;
            };
            case "RayQueryIntersection" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                default -> null;
            };
            case "RayQueryCommittedIntersectionType" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                default -> null;
            };
            case "RayQueryCandidateIntersectionType" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                default -> null;
            };
            case "PackedVectorFormat" -> switch (value) {
                case 0 -> EMPTY;
                default -> null;
            };
            case "CooperativeMatrixLayout" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 4202 -> EMPTY;
                case 4203 -> EMPTY;
                default -> null;
            };
            case "CooperativeMatrixUse" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                default -> null;
            };
            case "TensorClampMode" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                case 4 -> EMPTY;
                default -> null;
            };
            case "InitializationModeQualifier" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                default -> null;
            };
            case "LoadCacheControl" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                case 4 -> EMPTY;
                default -> null;
            };
            case "StoreCacheControl" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                default -> null;
            };
            case "NamedMaximumNumberOfRegisters" -> switch (value) {
                case 0 -> EMPTY;
                default -> null;
            };
            case "FPEncoding" -> switch (value) {
                case 0 -> EMPTY;
                case 4214 -> EMPTY;
                case 4215 -> EMPTY;
                case 4223 -> EMPTY;
                case 4224 -> EMPTY;
                case 4225 -> EMPTY;
                case 4226 -> EMPTY;
                case 4227 -> EMPTY;
                default -> null;
            };
            case "CooperativeVectorMatrixLayout" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                default -> null;
            };
            case "ComponentType" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                case 4 -> EMPTY;
                case 5 -> EMPTY;
                case 6 -> EMPTY;
                case 7 -> EMPTY;
                case 8 -> EMPTY;
                case 9 -> EMPTY;
                case 10 -> EMPTY;
                case 1000491000 -> EMPTY;
                case 1000491001 -> EMPTY;
                case 1000491002 -> EMPTY;
                case 1000491003 -> EMPTY;
                default -> null;
            };
            case "GatherModes" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                default -> null;
            };
            case "AccessShape" -> switch (value) {
                case 0 -> EMPTY;
                case 1 -> EMPTY;
                case 2 -> EMPTY;
                case 3 -> EMPTY;
                default -> null;
            };
            case "ImageOperands" -> bitParameters(value,
                    new int[] { 1, 2, 4, 8, 16, 32, 64, 128, 256, 512, 1024, 2048, 4096, 8192, 16384, 65536 },
                    new String[][] { new String[] { "IdRef" }, new String[] { "IdRef" }, new String[] { "IdRef", "IdRef" }, new String[] { "IdRef" }, new String[] { "IdRef" }, new String[] { "IdRef" }, new String[] { "IdRef" }, new String[] { "IdRef" }, new String[] { "IdScope" }, new String[] { "IdScope" }, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, new String[] { "IdRef" } });
            case "FPFastMathMode" -> bitParameters(value,
                    new int[] { 1, 2, 4, 8, 16, 65536, 131072, 262144 },
                    new String[][] { EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY });
            case "SelectionControl" -> bitParameters(value,
                    new int[] { 1, 2 },
                    new String[][] { EMPTY, EMPTY });
            case "LoopControl" -> bitParameters(value,
                    new int[] { 1, 2, 4, 8, 16, 32, 64, 128, 256, 65536, 131072, 262144, 524288, 1048576, 2097152, 4194304, 8388608, 16777216, 33554432, 268435456 },
                    new String[][] { EMPTY, EMPTY, EMPTY, new String[] { "LiteralInteger" }, new String[] { "LiteralInteger" }, new String[] { "LiteralInteger" }, new String[] { "LiteralInteger" }, new String[] { "LiteralInteger" }, new String[] { "LiteralInteger" }, new String[] { "LiteralInteger" }, new String[] { "LiteralInteger" }, new String[] { "LiteralInteger" }, new String[] { "LiteralInteger" }, new String[] { "LiteralInteger" }, new String[] { "LiteralInteger" }, new String[] { "LiteralInteger" }, EMPTY, new String[] { "LiteralInteger" }, new String[] { "LiteralInteger" }, new String[] { "LiteralInteger" } });
            case "FunctionControl" -> bitParameters(value,
                    new int[] { 1, 2, 4, 8, 65536 },
                    new String[][] { EMPTY, EMPTY, EMPTY, EMPTY, EMPTY });
            case "MemorySemantics" -> bitParameters(value,
                    new int[] { 2, 4, 8, 16, 64, 128, 256, 512, 1024, 2048, 4096, 8192, 16384, 32768 },
                    new String[][] { EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY });
            case "MemoryAccess" -> bitParameters(value,
                    new int[] { 1, 2, 4, 8, 16, 32, 65536, 131072 },
                    new String[][] { EMPTY, new String[] { "LiteralInteger" }, EMPTY, new String[] { "IdScope" }, new String[] { "IdScope" }, EMPTY, new String[] { "IdRef" }, new String[] { "IdRef" } });
            case "KernelProfilingInfo" -> bitParameters(value,
                    new int[] { 1 },
                    new String[][] { EMPTY });
            case "RayFlags" -> bitParameters(value,
                    new int[] { 1, 2, 4, 8, 16, 32, 64, 128, 256, 512, 1024 },
                    new String[][] { EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY });
            case "FragmentShadingRate" -> bitParameters(value,
                    new int[] { 1, 2, 4, 8 },
                    new String[][] { EMPTY, EMPTY, EMPTY, EMPTY });
            case "RawAccessChainOperands" -> bitParameters(value,
                    new int[] { 1, 2 },
                    new String[][] { EMPTY, EMPTY });
            case "CooperativeMatrixOperands" -> bitParameters(value,
                    new int[] { 1, 2, 4, 8, 16 },
                    new String[][] { EMPTY, EMPTY, EMPTY, EMPTY, EMPTY });
            case "CooperativeMatrixReduce" -> bitParameters(value,
                    new int[] { 1, 2, 4 },
                    new String[][] { EMPTY, EMPTY, EMPTY });
            case "TensorAddressingOperands" -> bitParameters(value,
                    new int[] { 1, 2, 4 },
                    new String[][] { new String[] { "IdRef" }, new String[] { "IdRef" }, new String[] { "IdRef" } });
            case "MatrixMultiplyAccumulateOperands" -> bitParameters(value,
                    new int[] { 1, 2, 4, 8, 16, 32, 64, 128, 256, 512, 1024, 2048, 4096, 8192, 16384, 32768, 65536, 131072, 262144, 524288 },
                    new String[][] { EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY });
            case "TensorOperands" -> bitParameters(value,
                    new int[] { 1, 2, 4, 8, 16 },
                    new String[][] { EMPTY, new String[] { "IdRef" }, new String[] { "IdRef" }, new String[] { "IdRef" }, EMPTY });
            default -> null;
        };
    }

    private static String[] bitParameters(int value, int[] masks, String[][] parameters) {
        if (value == 0) return EMPTY;
        int remaining = value;
        List<String> result = new ArrayList<>();
        for (int index = 0; index < masks.length; index++) {
            int mask = masks[index];
            if ((remaining & mask) == mask) {
                for (String parameter : parameters[index]) result.add(parameter);
                remaining &= ~mask;
            }
        }
        return remaining == 0 ? result.toArray(String[]::new) : null;
    }
}
