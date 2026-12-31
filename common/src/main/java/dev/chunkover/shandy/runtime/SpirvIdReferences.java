package dev.chunkover.shandy.runtime;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.math.BigInteger;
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
        int moduleVersion = word(code, start, 1);
        int bound = code.getInt(start + 3 * Integer.BYTES);
        if (bound <= 0) throw new IllegalArgumentException("SPIR-V id bound must be positive");

        // Reuse the complete core result-id table and its duplicate/bound checks.
        SpirvDeclarationIds.validate(code);

        Set<Integer> definitions = new HashSet<>();
        Set<Integer> constantInstructionIds = new HashSet<>();
        Set<Integer> specializationConstantIds = new HashSet<>();
        List<Integer> references = new ArrayList<>();
        Map<Integer, Integer> forwardPointerStorageClasses = new HashMap<>();
        Map<Integer, Integer> pointerStorageClasses = new HashMap<>();
        Map<Integer, Integer> resultTypes = new HashMap<>();
        Map<Integer, Integer> pointerPointeeTypes = new HashMap<>();
        Map<Integer, Integer> pointerTypeStorageClasses = new HashMap<>();
        Map<Integer, Integer> variableStorageClasses = new HashMap<>();
        Map<Integer, Integer> integerWidths = new HashMap<>();
        Map<Integer, Integer> floatWidths = new HashMap<>();
        Set<Integer> floatTypes = new HashSet<>();
        Map<Integer, Integer> integerSignedness = new HashMap<>();
        Map<Integer, Integer> typeOpcodes = new HashMap<>();
        Map<Integer, int[]> cooperativeMatrixParameters = new HashMap<>();
        Map<Integer, Integer> typeCounts = new HashMap<>();
        Map<Integer, Integer> elementTypes = new HashMap<>();
        Map<Integer, List<Integer>> structMembers = new HashMap<>();
        Map<Integer, Integer> imageSampledTypes = new HashMap<>();
        Map<Integer, int[]> imageParameters = new HashMap<>();
        Map<Integer, Integer> sampledImageImageTypes = new HashMap<>();
        Map<Integer, List<Integer>> functionTypeMembers = new HashMap<>();
        Map<Integer, BigInteger> integerConstants = new HashMap<>();
        Map<Integer, BigInteger> constantLiterals = new HashMap<>();
        Map<Integer, Integer> constantTypes = new HashMap<>();
        Map<Integer, Integer> arrayLengthIds = new HashMap<>();
        Map<Integer, BigInteger> arrayLengths = new HashMap<>();
        Map<Integer, List<Integer>> compositeConstantConstituents = new HashMap<>();
        Set<Integer> nullConstantIds = new HashSet<>();
        Set<Integer> typeDefinitions = new HashSet<>();
        Set<Integer> capabilities = new HashSet<>();
        Set<String> extensions = new HashSet<>();
        boolean usesCooperativeMatrix = false;
        int memoryModel = -1;
        List<Integer> typedResultTypeIds = new ArrayList<>();
        for (int cursor = 5; cursor < words;) {
            int header = word(code, start, cursor);
            int count = header >>> 16;
            int opcode = header & 0xffff;
            if (opcode >= 4456 && opcode <= 4460) usesCooperativeMatrix = true;
            if (count == 0 || count > words - cursor) {
                throw new IllegalArgumentException("Malformed SPIR-V instruction at word " + cursor);
            }

            int resultIndex = SpirvDeclarationIds.resultWordIndex(opcode);
            if (resultIndex != 0) {
                requireOperands(count, resultIndex + 1, opcode);
                int resultId = word(code, start, cursor + resultIndex);
                addId(definitions, resultId, bound, "result", opcode);
                if ((opcode >= 19 && opcode <= 39) || opcode == 4456) {
                    typeDefinitions.add(resultId);
                    typeOpcodes.put(resultId, opcode);
                }
                if (resultIndex == 2) {
                    if (opcode >= 41 && opcode <= 52) {
                        constantInstructionIds.add(word(code, start, cursor + resultIndex));
                    }
                    if (opcode == 50 || opcode == 52) {
                        specializationConstantIds.add(word(code, start, cursor + resultIndex));
                        constantTypes.put(word(code, start, cursor + resultIndex),
                                word(code, start, cursor + 1));
                    }
                    if (opcode == 46) {
                        nullConstantIds.add(word(code, start, cursor + resultIndex));
                    }
                    if (opcode == 44 || opcode == 51) {
                        List<Integer> constituents = new ArrayList<>();
                        for (int operand = cursor + 3; operand < cursor + count; operand++) {
                            constituents.add(word(code, start, operand));
                        }
                        compositeConstantConstituents.put(
                                word(code, start, cursor + resultIndex), constituents);
                    }
                    requireOperands(count, 3, opcode);
                    int resultTypeId = word(code, start, cursor + 1);
                    addId(references, resultTypeId, bound, "result type", opcode);
                    typedResultTypeIds.add(resultTypeId);
                    resultTypes.put(resultId, resultTypeId);
                }
                if (opcode == 23 || opcode == 24 || opcode == 28 || opcode == 29 || opcode == 4456) {
                    requireOperands(count, 3, opcode);
                    elementTypes.put(resultId, word(code, start, cursor + 2));
                }
                if (opcode == 4456) {
                    requireOperands(count, 7, opcode);
                    cooperativeMatrixParameters.put(resultId, new int[] {
                            word(code, start, cursor + 3), word(code, start, cursor + 4),
                            word(code, start, cursor + 5), word(code, start, cursor + 6)
                    });
                }
                if (opcode == 23 || opcode == 24) {
                    requireOperands(count, 4, opcode);
                    typeCounts.put(resultId, word(code, start, cursor + 3));
                }
                if (opcode == 28) {
                    requireOperands(count, 4, opcode);
                    arrayLengthIds.put(resultId, word(code, start, cursor + 3));
                }
                if (opcode == 25) { // OpTypeImage
                    if (count != 9 && count != 10) {
                        throw new IllegalArgumentException(
                                "SPIR-V OpTypeImage must have nine or ten words");
                    }
                    imageSampledTypes.put(resultId, word(code, start, cursor + 2));
                    int[] parameters = new int[7];
                    for (int index = 0; index < 6; index++) {
                        parameters[index] = word(code, start, cursor + 3 + index);
                    }
                    parameters[6] = count == 10 ? word(code, start, cursor + 9) : -1;
                    imageParameters.put(resultId, parameters);
                }
                if (opcode == 27) { // OpTypeSampledImage
                    requireOperands(count, 3, opcode);
                    sampledImageImageTypes.put(resultId, word(code, start, cursor + 2));
                }
                if (opcode == 30) {
                    List<Integer> members = new ArrayList<>();
                    for (int index = 2; index < count; index++) members.add(word(code, start, cursor + index));
                    structMembers.put(resultId, members);
                }
                if (opcode == 33) { // OpTypeFunction
                    requireOperands(count, 3, opcode);
                    List<Integer> members = new ArrayList<>();
                    for (int index = 2; index < count; index++) members.add(word(code, start, cursor + index));
                    functionTypeMembers.put(resultId, members);
                }
                if (opcode == 43) {
                    requireOperands(count, 4, opcode);
                    constantTypes.put(resultId, word(code, start, cursor + 1));
                    int literalWords = count - 3;
                    if (literalWords > 2) {
                        throw new IllegalArgumentException("Unsupported SPIR-V integer constant width");
                    }
                    BigInteger literal = unsignedWord(word(code, start, cursor + 3));
                    if (literalWords == 2) {
                        literal = unsignedWord(word(code, start, cursor + 4)).shiftLeft(32).or(literal);
                    }
                    constantLiterals.put(resultId, literal);
                }
                if (opcode == 21) {
                    requireOperands(count, 4, opcode);
                    int width = word(code, start, cursor + 2);
                    if (width <= 0) {
                        throw new IllegalArgumentException("SPIR-V integer type width must be positive");
                    }
                    integerWidths.put(resultId, width);
                    int signedness = word(code, start, cursor + 3);
                    if (signedness != 0 && signedness != 1) {
                        throw new IllegalArgumentException("SPIR-V integer signedness must be zero or one");
                    }
                    integerSignedness.put(resultId, signedness);
                }
                if (opcode == 22) {
                    requireOperands(count, 3, opcode);
                    int width = word(code, start, cursor + 2);
                    if (width <= 0) {
                        throw new IllegalArgumentException("SPIR-V float type width must be positive");
                    }
                    floatTypes.add(resultId);
                    floatWidths.put(resultId, width);
                }
            }
            if (opcode == 10) { // OpExtension
                extensions.add(readLiteralString(code, start, cursor + 1, count - 1));
            }
            if (opcode == 17) { // OpCapability
                requireOperands(count, 2, opcode);
                if (count != 2) {
                    throw new IllegalArgumentException("Malformed SPIR-V OpCapability");
                }
                capabilities.add(word(code, start, cursor + 1));
            }
            if (opcode == 14) { // OpMemoryModel
                if (count != 3 || memoryModel != -1) {
                    throw new IllegalArgumentException("Malformed or duplicate SPIR-V OpMemoryModel");
                }
                memoryModel = word(code, start, cursor + 2);
            }
            collectReferences(code, start, cursor, count, opcode, references, bound);
            collectForwardPointerMetadata(code, start, cursor, count, opcode,
                    forwardPointerStorageClasses, pointerStorageClasses);
            if (opcode == 59) { // OpVariable
                requireOperands(count, 4, opcode);
                variableStorageClasses.put(word(code, start, cursor + 2),
                        word(code, start, cursor + 3));
            }
            if (opcode == 32) {
                requireOperands(count, 4, opcode);
                int pointerTypeId = word(code, start, cursor + 1);
                int storageClass = word(code, start, cursor + 2);
                int pointeeTypeId = word(code, start, cursor + 3);
                pointerPointeeTypes.put(pointerTypeId, pointeeTypeId);
                pointerTypeStorageClasses.put(pointerTypeId, storageClass);
            }
            cursor += count;
        }

        for (Map.Entry<Integer, Integer> variable : variableStorageClasses.entrySet()) {
            Integer pointerType = resultTypes.get(variable.getKey());
            Integer pointeeType = pointerType == null ? null : pointerPointeeTypes.get(pointerType);
            if (pointeeType != null && containsCooperativeMatrixType(
                    pointeeType, typeOpcodes, elementTypes, structMembers, new HashSet<>())
                    && variable.getValue() != 6 && variable.getValue() != 7) {
                throw new IllegalArgumentException(
                        "SPIR-V cooperative matrix types may only be allocated in Private or Function storage");
            }
        }

        validateModuleEnumerantCapabilities(code, start, words, capabilities);

        if (usesCooperativeMatrix) {
            if (moduleVersion < 0x00010300) {
                throw new IllegalArgumentException(
                        "SPIR-V cooperative matrix requires SPIR-V version 1.3 or newer");
            }
            if (!extensions.contains("SPV_KHR_cooperative_matrix")) {
                throw new IllegalArgumentException(
                        "SPIR-V cooperative matrix instructions require SPV_KHR_cooperative_matrix");
            }
            if (capabilities.contains(1)) { // Shader
                if (!capabilities.contains(5345) || memoryModel != 3) {
                    throw new IllegalArgumentException(
                            "SPIR-V Shader cooperative matrix requires the Vulkan memory model");
                }
                if (moduleVersion < 0x00010500
                        && !extensions.contains("SPV_KHR_vulkan_memory_model")) {
                    throw new IllegalArgumentException(
                            "SPIR-V Shader cooperative matrix requires SPV_KHR_vulkan_memory_model before SPIR-V 1.5");
                }
            }
        }

        boolean declaresVulkanMemoryModel = memoryModel == 3;
        boolean hasVulkanMemoryModelCapability = capabilities.contains(5345);
        if (declaresVulkanMemoryModel != hasVulkanMemoryModelCapability) {
            throw new IllegalArgumentException(
                    "SPIR-V VulkanMemoryModel capability and Vulkan memory model must be declared together");
        }

        for (Map.Entry<Integer, BigInteger> literal : constantLiterals.entrySet()) {
            Integer width = integerWidths.get(constantTypes.get(literal.getKey()));
            if (width != null && width > 0 && width <= 64) {
                BigInteger value = literal.getValue();
                if (value.bitLength() > width) {
                    throw new IllegalArgumentException("SPIR-V integer constant exceeds its declared width");
                }
                Integer signedness = integerSignedness.get(constantTypes.get(literal.getKey()));
                if (Integer.valueOf(1).equals(signedness)
                        && value.testBit(width - 1)) {
                    value = value.subtract(BigInteger.ONE.shiftLeft(width));
                }
                integerConstants.put(literal.getKey(), value);
            }
        }
        validateCooperativeMatrixOperations(code, start, words, resultTypes, typeOpcodes,
                integerWidths, integerSignedness, elementTypes, cooperativeMatrixParameters,
                integerConstants);
        validateCooperativeMatrixArithmeticAndConversions(code, start, words, resultTypes,
                typeOpcodes, integerWidths, elementTypes, cooperativeMatrixParameters,
                integerConstants);
        validateCooperativeMatrixSelect(code, start, words, resultTypes, typeOpcodes,
                elementTypes, structMembers);
        validateCooperativeMatrixPhi(code, start, words, resultTypes, typeOpcodes,
                elementTypes, structMembers);
        validateCooperativeMatrixCompositeCreation(code, start, words, resultTypes,
                typeOpcodes, elementTypes);
        validateMemoryAccessCapabilities(code, start, words, resultTypes, typeOpcodes,
                pointerPointeeTypes, constantInstructionIds, integerConstants, constantTypes, integerWidths,
                specializationConstantIds, capabilities, references, bound);
        validateMemorySemanticsCapabilities(code, start, words, integerConstants,
                constantTypes, integerWidths, specializationConstantIds, capabilities);

        for (Map.Entry<Integer, Integer> arrayLength : arrayLengthIds.entrySet()) {
            BigInteger length = integerConstants.get(arrayLength.getValue());
            if (length == null) {
                throw new IllegalArgumentException(
                        "SPIR-V array length must reference a supported integer scalar constant");
            }
            if (length.signum() <= 0) {
                throw new IllegalArgumentException("SPIR-V array length must be a positive integer constant");
            }
            arrayLengths.put(arrayLength.getKey(), length);
        }

        validateForwardPointers(forwardPointerStorageClasses, pointerStorageClasses);
        validateImageConstantOperands(code, start, words, constantInstructionIds);
        validateAggregateTypes(typeDefinitions, typeOpcodes, typeCounts, elementTypes, floatTypes,
                integerWidths, structMembers, pointerPointeeTypes, imageSampledTypes, imageParameters,
                sampledImageImageTypes, functionTypeMembers, moduleVersion, capabilities);
        validatePointerOperations(code, start, words, resultTypes, pointerPointeeTypes,
                pointerTypeStorageClasses, integerWidths, typeOpcodes, typeCounts, elementTypes,
                structMembers, integerConstants, arrayLengths);
        validateImageOperations(code, start, words, moduleVersion, resultTypes, typeOpcodes,
                elementTypes, typeCounts, structMembers, integerWidths, integerSignedness, floatWidths,
                imageSampledTypes, imageParameters, sampledImageImageTypes, capabilities,
                memoryModel, constantInstructionIds, integerConstants, arrayLengths,
                compositeConstantConstituents, nullConstantIds);
        for (int typeId : typedResultTypeIds) {
            if (!typeDefinitions.contains(typeId)) {
                throw new IllegalArgumentException(
                        "SPIR-V typed result references non-type ID " + typeId);
            }
        }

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

    private static void validateCooperativeMatrixCompositeCreation(ByteBuffer code, int start,
            int words, Map<Integer, Integer> resultTypes, Map<Integer, Integer> typeOpcodes,
            Map<Integer, Integer> elementTypes) {
        for (int cursor = 5; cursor < words;) {
            int header = word(code, start, cursor);
            int count = header >>> 16;
            int opcode = header & 0xffff;
            if (opcode == 44 || opcode == 80) {
                int resultType = word(code, start, cursor + 1);
                if (Integer.valueOf(4456).equals(typeOpcodes.get(resultType))) {
                    if (count != 4) {
                        throw new IllegalArgumentException(
                                opcode == 44
                                        ? "SPIR-V cooperative matrix OpConstantComposite must have exactly one constituent"
                                        : "SPIR-V cooperative matrix OpCompositeConstruct must have exactly one constituent");
                    }
                    int constituent = word(code, start, cursor + 3);
                    int constituentType = resultTypes.getOrDefault(constituent, 0);
                    if (!Integer.valueOf(elementTypes.getOrDefault(resultType, 0))
                            .equals(constituentType)) {
                        throw new IllegalArgumentException(
                                "SPIR-V cooperative matrix composite constituent must match its scalar component type");
                    }
                }
            }
            cursor += count;
        }
    }

    private static void validateCooperativeMatrixOperations(ByteBuffer code, int start, int words,
            Map<Integer, Integer> resultTypes, Map<Integer, Integer> typeOpcodes,
            Map<Integer, Integer> integerWidths, Map<Integer, Integer> integerSignedness,
            Map<Integer, Integer> elementTypes, Map<Integer, int[]> matrixParameters,
            Map<Integer, BigInteger> integerConstants) {
        for (int cursor = 5; cursor < words;) {
            int header = word(code, start, cursor);
            int count = header >>> 16;
            int opcode = header & 0xffff;
            if (opcode == 4460) {
                if (count != 4) {
                    throw new IllegalArgumentException("Malformed SPIR-V OpCooperativeMatrixLengthKHR");
                }
                int resultType = word(code, start, cursor + 1);
                int matrixType = word(code, start, cursor + 3);
                if (!Integer.valueOf(21).equals(typeOpcodes.get(resultType))
                        || !Integer.valueOf(32).equals(integerWidths.get(resultType))
                        || !Integer.valueOf(0).equals(integerSignedness.get(resultType))) {
                    throw new IllegalArgumentException(
                            "SPIR-V Cooperative Matrix Length result type must be an unsigned 32-bit integer");
                }
                if (!Integer.valueOf(4456).equals(typeOpcodes.get(matrixType))) {
                    throw new IllegalArgumentException(
                            "SPIR-V Cooperative Matrix Length operand must be a cooperative matrix type");
                }
            } else if (opcode == 4459) {
                if (count != 6 && count != 7) {
                    throw new IllegalArgumentException("Malformed SPIR-V OpCooperativeMatrixMulAddKHR");
                }
                int resultType = word(code, start, cursor + 1);
                int aType = resultTypes.getOrDefault(word(code, start, cursor + 3), 0);
                int bType = resultTypes.getOrDefault(word(code, start, cursor + 4), 0);
                int cType = resultTypes.getOrDefault(word(code, start, cursor + 5), 0);
                if (!Integer.valueOf(4456).equals(typeOpcodes.get(resultType))
                        || !Integer.valueOf(4456).equals(typeOpcodes.get(aType))
                        || !Integer.valueOf(4456).equals(typeOpcodes.get(bType))
                        || !Integer.valueOf(4456).equals(typeOpcodes.get(cType))) {
                    throw new IllegalArgumentException(
                            "SPIR-V Cooperative Matrix MulAdd result and operands must be cooperative matrix types");
                }
                int[] result = matrixParameters.get(resultType);
                int[] a = matrixParameters.get(aType);
                int[] b = matrixParameters.get(bType);
                int[] c = matrixParameters.get(cType);
                if (result == null || a == null || b == null || c == null
                        || !sameConstantValue(result[0], a[0], integerConstants)
                        || !sameConstantValue(result[0], b[0], integerConstants)
                        || !sameConstantValue(result[0], c[0], integerConstants)
                        || !sameConstantValue(result[1], a[1], integerConstants)
                        || !sameConstantValue(result[1], c[1], integerConstants)
                        || !sameConstantValue(result[2], b[2], integerConstants)
                        || !sameConstantValue(result[2], c[2], integerConstants)
                        || !sameConstantValue(a[2], b[1], integerConstants)
                        || !sameConstantValue(result[3], c[3], integerConstants)
                        || !BigInteger.ZERO.equals(integerConstants.get(a[3]))
                        || !BigInteger.ONE.equals(integerConstants.get(b[3]))
                        || !BigInteger.valueOf(2).equals(integerConstants.get(c[3]))
                        || !BigInteger.valueOf(2).equals(integerConstants.get(result[3]))) {
                    throw new IllegalArgumentException(
                            "SPIR-V Cooperative Matrix MulAdd operand scopes, dimensions, or uses are incompatible");
                }
                if (count == 7) {
                    int mask = word(code, start, cursor + 6);
                    if ((mask & ~0x1f) != 0) {
                        throw new IllegalArgumentException(
                                "Unknown SPIR-V Cooperative Matrix Operands mask bits");
                    }
                    int[] operandTypes = { aType, bType, cType, resultType };
                    int[] signedBits = { 0x1, 0x2, 0x4, 0x8 };
                    for (int index = 0; index < signedBits.length; index++) {
                        if ((mask & signedBits[index]) != 0) {
                            int componentType = elementTypes.getOrDefault(operandTypes[index], 0);
                            if (!Integer.valueOf(21).equals(typeOpcodes.get(componentType))) {
                                throw new IllegalArgumentException(
                                        "Signed Cooperative Matrix operands require integer component types");
                            }
                        }
                    }
                }
            }
            cursor += count;
        }
    }

    private static void validateCooperativeMatrixArithmeticAndConversions(ByteBuffer code,
            int start, int words, Map<Integer, Integer> resultTypes,
            Map<Integer, Integer> typeOpcodes, Map<Integer, Integer> integerWidths,
            Map<Integer, Integer> elementTypes, Map<Integer, int[]> matrixParameters,
            Map<Integer, BigInteger> integerConstants) {
        for (int cursor = 5; cursor < words;) {
            int header = word(code, start, cursor);
            int count = header >>> 16;
            int opcode = header & 0xffff;
            if (opcode == 126 || opcode == 127) { // SNegate / FNegate
                if (count != 4) throw new IllegalArgumentException("Malformed SPIR-V cooperative matrix negate");
                int resultType = word(code, start, cursor + 1);
                int operandType = resultTypes.getOrDefault(word(code, start, cursor + 3), 0);
                if (isCooperativeMatrixType(resultType, typeOpcodes)
                        || isCooperativeMatrixType(operandType, typeOpcodes)) {
                    requireMatchingCooperativeMatrixTypes(resultType, operandType, typeOpcodes,
                            elementTypes, matrixParameters, integerConstants, "negate");
                    int componentType = elementTypes.getOrDefault(resultType, 0);
                    int requiredOpcode = opcode == 126 ? 21 : 22;
                    if (!Integer.valueOf(requiredOpcode).equals(typeOpcodes.get(componentType))) {
                        throw new IllegalArgumentException(
                                "SPIR-V cooperative matrix negate has an incompatible component type");
                    }
                }
            } else if (opcode >= 128 && opcode <= 136) { // integer/floating binary arithmetic
                if (count != 5) throw new IllegalArgumentException("Malformed SPIR-V cooperative matrix arithmetic");
                int resultType = word(code, start, cursor + 1);
                int leftType = resultTypes.getOrDefault(word(code, start, cursor + 3), 0);
                int rightType = resultTypes.getOrDefault(word(code, start, cursor + 4), 0);
                if (isCooperativeMatrixType(resultType, typeOpcodes)
                        || isCooperativeMatrixType(leftType, typeOpcodes)
                        || isCooperativeMatrixType(rightType, typeOpcodes)) {
                    requireMatchingCooperativeMatrixTypes(resultType, leftType, typeOpcodes,
                            elementTypes, matrixParameters, integerConstants, "binary arithmetic");
                    requireMatchingCooperativeMatrixTypes(resultType, rightType, typeOpcodes,
                            elementTypes, matrixParameters, integerConstants, "binary arithmetic");
                    int componentType = elementTypes.getOrDefault(resultType, 0);
                    boolean floating = opcode == 129 || opcode == 131 || opcode == 133 || opcode == 136;
                    if (!Integer.valueOf(floating ? 22 : 21).equals(typeOpcodes.get(componentType))) {
                        throw new IllegalArgumentException(
                                "SPIR-V cooperative matrix arithmetic has an incompatible component type");
                    }
                }
            } else if (opcode == 143) { // OpMatrixTimesScalar
                if (count != 5) throw new IllegalArgumentException("Malformed SPIR-V OpMatrixTimesScalar");
                int resultType = word(code, start, cursor + 1);
                int matrixType = resultTypes.getOrDefault(word(code, start, cursor + 3), 0);
                if (isCooperativeMatrixType(resultType, typeOpcodes)
                        || isCooperativeMatrixType(matrixType, typeOpcodes)) {
                    requireMatchingCooperativeMatrixTypes(resultType, matrixType, typeOpcodes,
                            elementTypes, matrixParameters, integerConstants, "matrix-times-scalar");
                    int scalarType = resultTypes.getOrDefault(word(code, start, cursor + 4), 0);
                    if (scalarType != elementTypes.getOrDefault(resultType, 0)) {
                        throw new IllegalArgumentException(
                                "SPIR-V cooperative matrix scalar operand must match its component type");
                    }
                }
            } else if (opcode >= 109 && opcode <= 115 || opcode == 124) {
                if (count != 4) throw new IllegalArgumentException("Malformed SPIR-V cooperative matrix conversion");
                int resultType = word(code, start, cursor + 1);
                int operandType = resultTypes.getOrDefault(word(code, start, cursor + 3), 0);
                if (isCooperativeMatrixType(resultType, typeOpcodes)
                        || isCooperativeMatrixType(operandType, typeOpcodes)) {
                    if (!isCooperativeMatrixType(resultType, typeOpcodes)
                            || !isCooperativeMatrixType(operandType, typeOpcodes)) {
                        throw new IllegalArgumentException(
                                "SPIR-V cooperative matrix conversion requires cooperative matrix source and result types");
                    }
                    int[] result = matrixParameters.get(resultType);
                    int[] operand = matrixParameters.get(operandType);
                    if (result == null || operand == null
                            || !sameConstantValue(result[0], operand[0], integerConstants)
                            || !sameConstantValue(result[1], operand[1], integerConstants)
                            || !sameConstantValue(result[2], operand[2], integerConstants)
                            || !sameConstantValue(result[3], operand[3], integerConstants)) {
                        throw new IllegalArgumentException(
                                "SPIR-V cooperative matrix conversion must preserve scope, dimensions, and use");
                    }
                    int destinationComponent = elementTypes.getOrDefault(resultType, 0);
                    int sourceComponent = elementTypes.getOrDefault(operandType, 0);
                    int destinationOpcode = typeOpcodes.getOrDefault(destinationComponent, 0);
                    int sourceOpcode = typeOpcodes.getOrDefault(sourceComponent, 0);
                    boolean valid = switch (opcode) {
                        case 109, 110 -> sourceOpcode == 22 && destinationOpcode == 21;
                        case 111, 112 -> sourceOpcode == 21 && destinationOpcode == 22;
                        case 113, 114 -> sourceOpcode == 21 && destinationOpcode == 21;
                        case 115 -> sourceOpcode == 22 && destinationOpcode == 22;
                        case 124 -> sourceOpcode == 21 && destinationOpcode == 21
                                && Integer.valueOf(integerWidths.getOrDefault(sourceComponent, -1))
                                        .equals(integerWidths.get(destinationComponent));
                        default -> false;
                    };
                    if (!valid) {
                        throw new IllegalArgumentException(
                                "SPIR-V cooperative matrix conversion has incompatible component types");
                    }
                }
            }
            cursor += count;
        }
    }

    private static void validateCooperativeMatrixSelect(ByteBuffer code, int start, int words,
            Map<Integer, Integer> resultTypes, Map<Integer, Integer> typeOpcodes,
            Map<Integer, Integer> elementTypes, Map<Integer, List<Integer>> structMembers) {
        for (int cursor = 5; cursor < words;) {
            int header = word(code, start, cursor);
            int count = header >>> 16;
            int opcode = header & 0xffff;
            if (opcode == 169) { // OpSelect
                if (count != 6) {
                    throw new IllegalArgumentException("Malformed SPIR-V OpSelect");
                }
                int resultType = word(code, start, cursor + 1);
                if (containsCooperativeMatrixType(resultType, typeOpcodes, elementTypes,
                        structMembers, new HashSet<>())) {
                    int conditionType = resultTypes.getOrDefault(word(code, start, cursor + 3), 0);
                    if (!Integer.valueOf(20).equals(typeOpcodes.get(conditionType))) {
                        throw new IllegalArgumentException(
                                "SPIR-V OpSelect with a cooperative matrix result requires a scalar Boolean condition");
                    }
                }
            }
            cursor += count;
        }
    }

    private static void validateCooperativeMatrixPhi(ByteBuffer code, int start, int words,
            Map<Integer, Integer> resultTypes, Map<Integer, Integer> typeOpcodes,
            Map<Integer, Integer> elementTypes, Map<Integer, List<Integer>> structMembers) {
        for (int cursor = 5; cursor < words;) {
            int header = word(code, start, cursor);
            int count = header >>> 16;
            int opcode = header & 0xffff;
            if (opcode == 245) { // OpPhi
                if (count < 5 || (count & 1) == 0) {
                    throw new IllegalArgumentException("Malformed SPIR-V OpPhi");
                }
                int resultType = word(code, start, cursor + 1);
                if (containsCooperativeMatrixType(resultType, typeOpcodes, elementTypes,
                        structMembers, new HashSet<>())) {
                    for (int operand = cursor + 3; operand < cursor + count; operand += 2) {
                        int incomingValue = word(code, start, operand);
                        Integer incomingType = resultTypes.get(incomingValue);
                        if (incomingType == null || !incomingType.equals(resultType)) {
                            throw new IllegalArgumentException(
                                    "SPIR-V OpPhi incoming values must match the cooperative matrix result type");
                        }
                    }
                }
            }
            cursor += count;
        }
    }

    private static boolean isCooperativeMatrixType(int typeId, Map<Integer, Integer> typeOpcodes) {
        return Integer.valueOf(4456).equals(typeOpcodes.get(typeId));
    }

    private static void requireMatchingCooperativeMatrixTypes(int resultType, int operandType,
            Map<Integer, Integer> typeOpcodes, Map<Integer, Integer> elementTypes,
            Map<Integer, int[]> matrixParameters, Map<Integer, BigInteger> integerConstants,
            String operation) {
        if (!isCooperativeMatrixType(resultType, typeOpcodes)
                || !isCooperativeMatrixType(operandType, typeOpcodes)) {
            throw new IllegalArgumentException(
                    "SPIR-V cooperative matrix " + operation + " requires cooperative matrix types");
        }
        int[] result = matrixParameters.get(resultType);
        int[] operand = matrixParameters.get(operandType);
        if (result == null || operand == null
                || !sameConstantValue(result[0], operand[0], integerConstants)
                || !sameConstantValue(result[1], operand[1], integerConstants)
                || !sameConstantValue(result[2], operand[2], integerConstants)
                || !sameConstantValue(result[3], operand[3], integerConstants)
                || !Integer.valueOf(elementTypes.getOrDefault(resultType, 0))
                        .equals(elementTypes.get(operandType))) {
            throw new IllegalArgumentException(
                    "SPIR-V cooperative matrix " + operation + " operands must have matching types");
        }
    }

    private static boolean sameConstantValue(int leftId, int rightId,
            Map<Integer, BigInteger> integerConstants) {
        BigInteger left = integerConstants.get(leftId);
        BigInteger right = integerConstants.get(rightId);
        return left != null && right != null ? left.equals(right) : leftId == rightId;
    }

    private static boolean containsCooperativeMatrixType(int typeId,
            Map<Integer, Integer> typeOpcodes, Map<Integer, Integer> elementTypes,
            Map<Integer, List<Integer>> structMembers, Set<Integer> visited) {
        if (!visited.add(typeId)) return false;
        Integer opcode = typeOpcodes.get(typeId);
        if (Integer.valueOf(4456).equals(opcode)) return true;
        if (opcode == null) return false;
        if (opcode == 23 || opcode == 24 || opcode == 28 || opcode == 29) {
            Integer elementType = elementTypes.get(typeId);
            return elementType != null && containsCooperativeMatrixType(
                    elementType, typeOpcodes, elementTypes, structMembers, visited);
        }
        if (opcode == 30) {
            for (int memberType : structMembers.getOrDefault(typeId, List.of())) {
                if (containsCooperativeMatrixType(
                        memberType, typeOpcodes, elementTypes, structMembers, visited)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String readLiteralString(ByteBuffer code, int start, int firstWord, int wordCount) {
        if (wordCount <= 0) {
            throw new IllegalArgumentException("SPIR-V literal string must not be empty");
        }
        StringBuilder value = new StringBuilder();
        boolean terminated = false;
        for (int index = 0; index < wordCount; index++) {
            int word = word(code, start, firstWord + index);
            for (int shift = 0; shift < 32; shift += 8) {
                int character = (word >>> shift) & 0xff;
                if (terminated) {
                    if (character != 0) {
                        throw new IllegalArgumentException(
                                "SPIR-V literal string has non-zero data after its terminator");
                    }
                } else if (character == 0) {
                    terminated = true;
                } else {
                    value.append((char) character);
                }
            }
        }
        if (!terminated) {
            throw new IllegalArgumentException("SPIR-V literal string is not null-terminated");
        }
        return value.toString();
    }

    private static void validateAggregateTypes(Set<Integer> typeDefinitions,
            Map<Integer, Integer> typeOpcodes, Map<Integer, Integer> typeCounts,
            Map<Integer, Integer> elementTypes, Set<Integer> floatTypes,
            Map<Integer, Integer> integerWidths, Map<Integer, List<Integer>> structMembers,
            Map<Integer, Integer> pointerPointeeTypes,
            Map<Integer, Integer> imageSampledTypes,
            Map<Integer, int[]> imageParameters,
            Map<Integer, Integer> sampledImageImageTypes,
            Map<Integer, List<Integer>> functionTypeMembers, int moduleVersion,
            Set<Integer> capabilities) {
        for (Map.Entry<Integer, Integer> type : typeOpcodes.entrySet()) {
            int typeId = type.getKey();
            int opcode = type.getValue();
            if (opcode == 23) { // OpTypeVector
                Integer componentType = elementTypes.get(typeId);
                Integer componentOpcode = componentType == null ? null : typeOpcodes.get(componentType);
                Integer count = typeCounts.get(typeId);
                if (componentOpcode == null || (componentOpcode != 21 && componentOpcode != 22)) {
                    throw new IllegalArgumentException(
                            "SPIR-V vector component type must be a scalar integer or float");
                }
                if (count == null || count < 2 || count > 4) {
                    throw new IllegalArgumentException(
                            "SPIR-V vector component count must be between two and four");
                }
            } else if (opcode == 24) { // OpTypeMatrix
                Integer columnType = elementTypes.get(typeId);
                Integer columnOpcode = columnType == null ? null : typeOpcodes.get(columnType);
                Integer columnCount = typeCounts.get(typeId);
                Integer scalarType = columnType == null ? null : elementTypes.get(columnType);
                if (columnOpcode == null || columnOpcode != 23
                        || scalarType == null || !floatTypes.contains(scalarType)) {
                    throw new IllegalArgumentException(
                            "SPIR-V matrix column type must be a vector of floating-point scalars");
                }
                if (columnCount == null || columnCount < 2 || columnCount > 4) {
                    throw new IllegalArgumentException(
                            "SPIR-V matrix column count must be between two and four");
                }
            } else if (opcode == 28 || opcode == 29) { // OpTypeArray / OpTypeRuntimeArray
                requireTypeReference(typeDefinitions, elementTypes.get(typeId),
                        "SPIR-V array element must be a type");
            } else if (opcode == 30) { // OpTypeStruct
                for (int memberType : structMembers.getOrDefault(typeId, List.of())) {
                    requireTypeReference(typeDefinitions, memberType,
                            "SPIR-V struct member must reference a type");
                }
            } else if (opcode == 25) { // OpTypeImage
                Integer sampledType = imageSampledTypes.get(typeId);
                Integer sampledOpcode = sampledType == null ? null : typeOpcodes.get(sampledType);
                if (sampledOpcode == null || (sampledOpcode != 19
                        && sampledOpcode != 21 && sampledOpcode != 22)) {
                    throw new IllegalArgumentException(
                            "SPIR-V image sampled type must be void or a scalar integer or float");
                }
                int[] parameters = imageParameters.get(typeId);
                int dim = parameters[0];
                if (!((dim >= 0 && dim <= 6) || dim == 4173)) {
                    throw new IllegalArgumentException("SPIR-V image Dim is not a supported enumerant");
                }
                int depth = parameters[1];
                int arrayed = parameters[2];
                int multisampled = parameters[3];
                int sampled = parameters[4];
                int format = parameters[5];
                int accessQualifier = parameters[6];
                if (format < 0 || format > 41) {
                    throw new IllegalArgumentException(
                            "SPIR-V image format is not a supported enumerant");
                }
                if ((format == 40 || format == 41) && !capabilities.contains(5016)) {
                    throw new IllegalArgumentException(
                            "SPIR-V R64 image formats require Int64ImageEXT capability");
                }
                if (requiresStorageImageExtendedFormats(format)
                        && !capabilities.contains(49)) {
                    throw new IllegalArgumentException(
                            "SPIR-V image format requires StorageImageExtendedFormats capability");
                }
                if (format != 0) {
                    if (sampledOpcode == 19) {
                        throw new IllegalArgumentException(
                                "SPIR-V image with a known format must not use OpTypeVoid as its sampled type");
                    }
                    boolean integerSampledType = sampledOpcode == 21;
                    boolean integerFormat = format >= 21;
                    if (integerSampledType != integerFormat) {
                        throw new IllegalArgumentException(
                                "SPIR-V image format numeric category must match its sampled type");
                    }
                    if (integerSampledType) {
                        int sampledWidth = integerWidths.getOrDefault(sampledType, 0);
                        boolean int64Format = format == 40 || format == 41;
                        if ((int64Format && sampledWidth != 64)
                                || (!int64Format && sampledWidth != 32)) {
                            throw new IllegalArgumentException(
                                    "SPIR-V integer image format width must match its sampled type");
                        }
                    }
                }
                if (sampledOpcode == 21 && integerWidths.getOrDefault(sampledType, 0) == 64
                        && !capabilities.contains(5016)) {
                    throw new IllegalArgumentException(
                            "SPIR-V 64-bit integer image sampled types require Int64ImageEXT capability");
                }
                if (depth < 0 || depth > 2) {
                    throw new IllegalArgumentException("SPIR-V image Depth must be zero, one, or two");
                }
                if ((arrayed != 0 && arrayed != 1)
                        || (multisampled != 0 && multisampled != 1)) {
                    throw new IllegalArgumentException("SPIR-V image Arrayed and MS must be zero or one");
                }
                if (sampled < 0 || sampled > 2) {
                    throw new IllegalArgumentException("SPIR-V image Sampled must be zero, one, or two");
                }
                if (accessQualifier != -1
                        && (accessQualifier < 0 || accessQualifier > 2)) {
                    throw new IllegalArgumentException("SPIR-V image Access Qualifier must be zero, one, or two");
                }
                if (accessQualifier == 0 || accessQualifier == 1) {
                    if (!capabilities.contains(6)) {
                        throw new IllegalArgumentException(
                                "SPIR-V image ReadOnly and WriteOnly access qualifiers require the Kernel capability");
                    }
                } else if (accessQualifier == 2 && !capabilities.contains(14)) {
                    throw new IllegalArgumentException(
                            "SPIR-V image ReadWrite access qualifier requires the ImageReadWrite capability");
                }
                if ((dim == 6 || dim == 4173) && (sampled != 2 || format != 0)) {
                    throw new IllegalArgumentException(
                            "SPIR-V SubpassData and TileImageDataEXT images require Sampled=2 and Unknown format");
                }
                if (dim == 4173 && sampledOpcode == 19) {
                    throw new IllegalArgumentException(
                            "SPIR-V TileImageDataEXT sampled type must not be void");
                }
                if (dim == 4173 && depth != 0) {
                    throw new IllegalArgumentException(
                            "SPIR-V TileImageDataEXT images require Depth=0");
                }
                if (dim == 4173 && arrayed != 0) {
                    throw new IllegalArgumentException(
                            "SPIR-V TileImageDataEXT images require Arrayed=0");
                }
            } else if (opcode == 4456) { // OpTypeCooperativeMatrixKHR
                Integer componentType = elementTypes.get(typeId);
                Integer componentOpcode = componentType == null ? null : typeOpcodes.get(componentType);
                if (componentOpcode == null || (componentOpcode != 21 && componentOpcode != 22)) {
                    throw new IllegalArgumentException(
                            "SPIR-V Cooperative Matrix component type must be a scalar integer or float");
                }
            } else if (opcode == 27) { // OpTypeSampledImage
                Integer imageType = sampledImageImageTypes.get(typeId);
                if (imageType == null || !Integer.valueOf(25).equals(typeOpcodes.get(imageType))) {
                    throw new IllegalArgumentException(
                            "SPIR-V sampled image must reference an image type");
                }
                int[] imageInfo = imageParameters.get(imageType);
                if (imageInfo[0] == 6 || imageInfo[0] == 4173
                        || (imageInfo[0] == 5 && moduleVersion >= 0x00010600)
                        || (imageInfo[4] != 0 && imageInfo[4] != 1)) {
                    throw new IllegalArgumentException(
                            "SPIR-V sampled image requires a non-SubpassData image and Sampled 0 or 1 (Buffer is unavailable in SPIR-V 1.6)");
                }
            } else if (opcode == 32) { // OpTypePointer
                requireTypeReference(typeDefinitions, pointerPointeeTypes.get(typeId),
                        "SPIR-V pointer pointee must reference a type");
            } else if (opcode == 33) { // OpTypeFunction
                for (int memberType : functionTypeMembers.getOrDefault(typeId, List.of())) {
                    requireTypeReference(typeDefinitions, memberType,
                            "SPIR-V function signature member must reference a type");
                }
            }
        }
    }

    private static void requireTypeReference(Set<Integer> typeDefinitions, Integer typeId,
            String message) {
        if (typeId == null || !typeDefinitions.contains(typeId)) {
            throw new IllegalArgumentException(message);
        }
    }

    private static void validatePointerOperations(ByteBuffer code, int start, int words,
            Map<Integer, Integer> resultTypes, Map<Integer, Integer> pointerPointeeTypes,
            Map<Integer, Integer> pointerTypeStorageClasses, Map<Integer, Integer> integerWidths,
            Map<Integer, Integer> typeOpcodes, Map<Integer, Integer> typeCounts,
            Map<Integer, Integer> elementTypes, Map<Integer, List<Integer>> structMembers,
            Map<Integer, BigInteger> integerConstants, Map<Integer, BigInteger> arrayLengths) {
        for (int cursor = 5; cursor < words;) {
            int header = word(code, start, cursor);
            int count = header >>> 16;
            int opcode = header & 0xffff;
            if (opcode == 65 || opcode == 66 || opcode == 67 || opcode == 70) {
                requireOperands(count, opcode == 67 || opcode == 70 ? 5 : 4, opcode);
                int resultId = word(code, start, cursor + 2);
                int basePointerId = word(code, start, cursor + 3);
                Integer resultPointerType = resultTypes.get(resultId);
                Integer basePointerType = resultTypes.get(basePointerId);
                Integer resultStorageClass = resultPointerType == null
                        ? null : pointerTypeStorageClasses.get(resultPointerType);
                Integer baseStorageClass = basePointerType == null
                        ? null : pointerTypeStorageClasses.get(basePointerType);
                if (resultStorageClass == null || baseStorageClass == null) {
                    throw new IllegalArgumentException(
                            "SPIR-V access chain result and base must have pointer types");
                }
                if (!resultStorageClass.equals(baseStorageClass)) {
                    throw new IllegalArgumentException(
                            "SPIR-V access chain result pointer storage class must match its base");
                }
                if (opcode == 67 || opcode == 70) {
                    int elementId = word(code, start, cursor + 4);
                    Integer elementType = resultTypes.get(elementId);
                    if (elementType == null || !integerWidths.containsKey(elementType)) {
                        throw new IllegalArgumentException(
                                "SPIR-V pointer access chain element must have an integer type");
                    }
                }
                int currentType = pointerPointeeTypes.get(basePointerType);
                int firstIndex = (opcode == 67 || opcode == 70) ? 5 : 4;
                for (int index = firstIndex; index < count; index++) {
                    int indexId = word(code, start, cursor + index);
                    Integer indexType = resultTypes.get(indexId);
                    if (indexType == null || !integerWidths.containsKey(indexType)) {
                        throw new IllegalArgumentException("SPIR-V access chain index must have an integer scalar type");
                    }
                    Integer currentOpcode = typeOpcodes.get(currentType);
                    if (currentOpcode == null) {
                        throw new IllegalArgumentException("SPIR-V access chain traverses a non-aggregate type");
                    }
                    if (currentOpcode == 30) {
                        BigInteger member = integerConstants.get(indexId);
                        List<Integer> members = structMembers.get(currentType);
                        if (member == null || member.signum() < 0
                                || member.compareTo(BigInteger.valueOf(members.size())) >= 0) {
                            throw new IllegalArgumentException("SPIR-V struct access chain index must be an in-range integer constant");
                        }
                        currentType = members.get(member.intValue());
                    } else if (currentOpcode == 28 || currentOpcode == 29 || currentOpcode == 23 || currentOpcode == 24) {
                        BigInteger constantIndex = integerConstants.get(indexId);
                        Integer aggregateCount = typeCounts.get(currentType);
                        BigInteger knownLength = currentOpcode == 28 ? arrayLengths.get(currentType)
                                : aggregateCount == null ? null : BigInteger.valueOf(aggregateCount);
                        if (constantIndex != null && constantIndex.signum() < 0) {
                            throw new IllegalArgumentException("SPIR-V access chain index must not be negative");
                        }
                        if (constantIndex != null && knownLength != null
                                && constantIndex.compareTo(knownLength) >= 0) {
                            throw new IllegalArgumentException("SPIR-V access chain index exceeds aggregate length");
                        }
                        currentType = elementTypes.get(currentType);
                    } else {
                        throw new IllegalArgumentException("SPIR-V access chain traverses an unsupported aggregate type");
                    }
                }
                if (!currentTypeEquals(currentType, resultPointerType, pointerPointeeTypes)) {
                    throw new IllegalArgumentException("SPIR-V access chain result pointee type does not match indexed base type");
                }
            } else if (opcode == 61) { // OpLoad
                requireOperands(count, 4, opcode);
                int resultTypeId = word(code, start, cursor + 1);
                int pointerId = word(code, start, cursor + 3);
                Integer pointerTypeId = resultTypes.get(pointerId);
                Integer pointeeTypeId = pointerTypeId == null
                        ? null : pointerPointeeTypes.get(pointerTypeId);
                if (pointeeTypeId == null) {
                    throw new IllegalArgumentException("SPIR-V OpLoad pointer operand must have a pointer type");
                }
                if (pointeeTypeId != resultTypeId) {
                    throw new IllegalArgumentException("SPIR-V OpLoad result type does not match pointer pointee type");
                }
            } else if (opcode == 62) { // OpStore
                requireOperands(count, 3, opcode);
                int pointerId = word(code, start, cursor + 1);
                int objectId = word(code, start, cursor + 2);
                Integer pointerTypeId = resultTypes.get(pointerId);
                Integer pointeeTypeId = pointerTypeId == null
                        ? null : pointerPointeeTypes.get(pointerTypeId);
                if (pointeeTypeId == null) {
                    throw new IllegalArgumentException("SPIR-V OpStore pointer operand must have a pointer type");
                }
                Integer objectTypeId = resultTypes.get(objectId);
                if (objectTypeId == null || !pointeeTypeId.equals(objectTypeId)) {
                    throw new IllegalArgumentException("SPIR-V OpStore object type does not match pointer pointee type");
                }
            }
            cursor += count;
        }
    }

    private static boolean requiresStorageImageExtendedFormats(int format) {
        return (format >= 6 && format <= 20)
                || (format >= 25 && format <= 29)
                || (format >= 34 && format <= 39);
    }

    private static void validateImageOperations(ByteBuffer code, int start, int words,
            int moduleVersion, Map<Integer, Integer> resultTypes, Map<Integer, Integer> typeOpcodes,
            Map<Integer, Integer> elementTypes, Map<Integer, Integer> typeCounts,
            Map<Integer, List<Integer>> structMembers,
            Map<Integer, Integer> integerWidths, Map<Integer, Integer> integerSignedness,
            Map<Integer, Integer> floatWidths, Map<Integer, Integer> imageSampledTypes,
            Map<Integer, int[]> imageParameters,
            Map<Integer, Integer> sampledImageImageTypes, Set<Integer> capabilities,
            int memoryModel, Set<Integer> constantInstructionIds,
            Map<Integer, BigInteger> integerConstants,
            Map<Integer, BigInteger> arrayLengths,
            Map<Integer, List<Integer>> compositeConstantConstituents,
            Set<Integer> nullConstantIds) {
        for (int cursor = 5; cursor < words;) {
            int header = word(code, start, cursor);
            int count = header >>> 16;
            int opcode = header & 0xffff;
            validateImageOperandCapabilities(code, start, cursor, count, opcode, capabilities);
            if (opcode >= 87 && opcode <= 94) {
                validateImageSample(code, start, cursor, count, opcode, resultTypes,
                        typeOpcodes, elementTypes, typeCounts, integerWidths, floatWidths,
                        imageSampledTypes, imageParameters, sampledImageImageTypes, capabilities);
            } else if (opcode == 96 || opcode == 97) { // OpImageGather / OpImageDrefGather
                if (count < 6) throw new IllegalArgumentException("Malformed SPIR-V image gather instruction");
                int resultType = word(code, start, cursor + 1);
                int sampledImageId = word(code, start, cursor + 3);
                int coordinateId = word(code, start, cursor + 4);
                Integer sampledImageType = resultTypes.get(sampledImageId);
                if (!Integer.valueOf(27).equals(sampledImageType == null ? null : typeOpcodes.get(sampledImageType))) {
                    throw new IllegalArgumentException("SPIR-V image gather requires an OpTypeSampledImage operand");
                }
                Integer imageType = sampledImageImageTypes.get(sampledImageType);
                if (imageType == null || !Integer.valueOf(25).equals(typeOpcodes.get(imageType))) {
                    throw new IllegalArgumentException("SPIR-V image gather has an invalid image type");
                }
                int[] imageInfo = imageParameters.get(imageType);
                if (imageInfo[4] != 1 || imageInfo[3] != 0
                        || (imageInfo[0] != 1 && imageInfo[0] != 2 && imageInfo[0] != 4)) {
                    throw new IllegalArgumentException("SPIR-V image gather requires a sampled, non-multisampled 2D, Cube, or Rect image");
                }
                int coordinateType = resultTypes.getOrDefault(coordinateId, 0);
                Integer coordinateComponent = numericComponentType(coordinateType, typeOpcodes, elementTypes);
                if (coordinateComponent == null || !isFloat32(coordinateComponent, typeOpcodes, floatWidths)) {
                    throw new IllegalArgumentException("SPIR-V image gather coordinates must use 32-bit floating-point components");
                }
                int expectedCoordinates = imageCoordinateComponents(imageInfo[0]) + imageInfo[2];
                int actualCoordinates = Integer.valueOf(23).equals(typeOpcodes.get(coordinateType))
                        ? typeCounts.getOrDefault(coordinateType, 0) : 1;
                if (actualCoordinates != expectedCoordinates) {
                    throw new IllegalArgumentException("SPIR-V image gather coordinate dimension does not match image Dim and Arrayed");
                }
                Integer resultComponent = numericComponentType(resultType, typeOpcodes, elementTypes);
                if (!Integer.valueOf(23).equals(typeOpcodes.get(resultType))
                        || typeCounts.getOrDefault(resultType, 0) != 4
                        || resultComponent == null || !resultComponent.equals(imageSampledTypes.get(imageType))) {
                    throw new IllegalArgumentException("SPIR-V image gather result must be a four-component vector matching the sampled type");
                }
                if (opcode == 96) {
                    Integer componentType = resultTypes.get(word(code, start, cursor + 5));
                    if (componentType == null || !Integer.valueOf(21).equals(typeOpcodes.get(componentType))
                            || !Integer.valueOf(32).equals(integerWidths.get(componentType))) {
                        throw new IllegalArgumentException("SPIR-V OpImageGather Component must be a 32-bit integer scalar");
                    }
                } else {
                    Integer drefType = resultTypes.get(word(code, start, cursor + 5));
                    if (drefType == null || !drefType.equals(imageSampledTypes.get(imageType))
                            || !isFloat32(drefType, typeOpcodes, floatWidths)) {
                        throw new IllegalArgumentException("SPIR-V OpImageDrefGather Dref must match the image's 32-bit floating-point sampled type");
                    }
                    if (imageInfo[1] != 1) {
                        throw new IllegalArgumentException("SPIR-V OpImageDrefGather requires a depth-reference image");
                    }
                }
                if (count > 6) {
                    int mask = word(code, start, cursor + 6);
                    validateGatherImageOperands(mask);
                    if ((mask & (0x10 | 0x20)) != 0 && !capabilities.contains(25)) {
                        throw new IllegalArgumentException(
                                "SPIR-V Offset and ConstOffsets require ImageGatherExtended capability");
                    }
                    if ((mask & (0x8 | 0x10)) != 0) {
                        int offsetBit = (mask & 0x8) != 0 ? 0x8 : 0x10;
                        validateImageOffsetOperand(code, start, cursor, 6, mask,
                                imageInfo, resultTypes, typeOpcodes, typeCounts,
                                integerWidths, elementTypes, offsetBit);
                    }
                    if ((mask & 0x20) != 0) {
                        validateConstOffsetsOperand(code, start, cursor, 6, mask,
                                imageInfo, resultTypes, typeOpcodes, elementTypes,
                                typeCounts, integerWidths, constantInstructionIds, arrayLengths,
                                compositeConstantConstituents, nullConstantIds);
                    }
                }
            } else if (opcode == 95) { // OpImageFetch
                if (count < 5) throw new IllegalArgumentException("Malformed SPIR-V OpImageFetch");
                int resultType = word(code, start, cursor + 1);
                int imageId = word(code, start, cursor + 3);
                int coordinateId = word(code, start, cursor + 4);
                Integer imageType = resultTypes.get(imageId);
                if (!Integer.valueOf(25).equals(imageType == null ? null : typeOpcodes.get(imageType))) {
                    throw new IllegalArgumentException("SPIR-V OpImageFetch operand must have OpTypeImage");
                }
                int[] imageInfo = imageParameters.get(imageType);
                if (imageInfo[4] != 1 || imageInfo[0] == 6 || imageInfo[0] == 4173) {
                    throw new IllegalArgumentException("SPIR-V OpImageFetch requires a sampled, non-SubpassData image");
                }
                int coordinateType = resultTypes.getOrDefault(coordinateId, 0);
                Integer coordinateComponent = numericComponentType(coordinateType, typeOpcodes, elementTypes);
                if (coordinateComponent == null || !Integer.valueOf(21).equals(typeOpcodes.get(coordinateComponent))
                        || !Integer.valueOf(32).equals(integerWidths.get(coordinateComponent))) {
                    throw new IllegalArgumentException("SPIR-V OpImageFetch coordinates must use 32-bit integer components");
                }
                int expectedCoordinates = imageCoordinateComponents(imageInfo[0]);
                if (expectedCoordinates > 0) expectedCoordinates += imageInfo[2];
                int actualCoordinates = Integer.valueOf(23).equals(typeOpcodes.get(coordinateType))
                        ? typeCounts.getOrDefault(coordinateType, 0) : 1;
                if (expectedCoordinates <= 0 || actualCoordinates != expectedCoordinates) {
                    throw new IllegalArgumentException("SPIR-V OpImageFetch coordinate dimension does not match image Dim and Arrayed");
                }
                Integer resultComponent = numericComponentType(resultType, typeOpcodes, elementTypes);
                if (!Integer.valueOf(23).equals(typeOpcodes.get(resultType))
                        || typeCounts.getOrDefault(resultType, 0) != 4
                        || resultComponent == null
                        || !resultComponent.equals(imageSampledTypes.get(imageType))) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageFetch result must be a four-component vector matching the image sampled type");
                }
                int maskIndex = 5;
                int mask = count == maskIndex ? 0 : word(code, start, cursor + maskIndex);
                validateFetchImageOperands(code, start, cursor, count, maskIndex, mask,
                        imageInfo, resultTypes, typeOpcodes, integerWidths, typeCounts, elementTypes);
            } else if (opcode == 105) { // OpImageQueryLod
                if (count != 5) {
                    throw new IllegalArgumentException("Malformed SPIR-V OpImageQueryLod");
                }
                int resultType = word(code, start, cursor + 1);
                int sampledImageId = word(code, start, cursor + 3);
                int coordinateId = word(code, start, cursor + 4);
                Integer sampledImageType = resultTypes.get(sampledImageId);
                if (!Integer.valueOf(27).equals(sampledImageType == null
                        ? null : typeOpcodes.get(sampledImageType))) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageQueryLod requires an OpTypeSampledImage operand");
                }
                Integer imageType = sampledImageImageTypes.get(sampledImageType);
                if (imageType == null || !Integer.valueOf(25).equals(typeOpcodes.get(imageType))) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageQueryLod sampled image has no valid image type");
                }
                int[] imageInfo = imageParameters.get(imageType);
                if (imageInfo[0] == 5 || imageInfo[0] == 6 || imageInfo[0] == 4173
                        || imageInfo[3] != 0 || imageInfo[4] != 1) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageQueryLod requires a non-buffer, non-MS sampled image");
                }
                Integer resultComponent = numericComponentType(
                        resultType, typeOpcodes, elementTypes);
                if (!Integer.valueOf(23).equals(typeOpcodes.get(resultType))
                        || typeCounts.getOrDefault(resultType, 0) != 2
                        || resultComponent == null || !isFloat32(resultComponent, typeOpcodes, floatWidths)) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageQueryLod result must be a two-component 32-bit float vector");
                }
                int coordinateType = resultTypes.getOrDefault(coordinateId, 0);
                Integer coordinateComponent = numericComponentType(
                        coordinateType, typeOpcodes, elementTypes);
                if (coordinateComponent == null
                        || !isFloat32(coordinateComponent, typeOpcodes, floatWidths)) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageQueryLod coordinate must use 32-bit floating-point components");
                }
                int expectedComponents = imageCoordinateComponents(imageInfo[0]) + imageInfo[2];
                int actualComponents = Integer.valueOf(23).equals(typeOpcodes.get(coordinateType))
                        ? typeCounts.getOrDefault(coordinateType, 0) : 1;
                if (expectedComponents <= 0 || actualComponents != expectedComponents) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageQueryLod coordinate dimension does not match the sampled image");
                }
            } else if (opcode == 103) { // OpImageQuerySizeLod
                if (count != 5) {
                    throw new IllegalArgumentException("Malformed SPIR-V OpImageQuerySizeLod");
                }
                int resultType = word(code, start, cursor + 1);
                int imageId = word(code, start, cursor + 3);
                int lodId = word(code, start, cursor + 4);
                Integer imageType = resultTypes.get(imageId);
                if (!Integer.valueOf(25).equals(imageType == null ? null : typeOpcodes.get(imageType))) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageQuerySizeLod operand must have OpTypeImage");
                }
                validateImageQuerySizeResult(resultType, imageParameters.get(imageType),
                        typeOpcodes, typeCounts, integerWidths, elementTypes);
                requireImageQueryIntegerScalar(resultTypes.getOrDefault(lodId, 0),
                        typeOpcodes, integerWidths, "OpImageQuerySizeLod Lod");
            } else if (opcode == 106 || opcode == 107) { // OpImageQueryLevels / OpImageQuerySamples
                if (count != 4) {
                    throw new IllegalArgumentException("Malformed SPIR-V image query scalar instruction");
                }
                int resultType = word(code, start, cursor + 1);
                int imageId = word(code, start, cursor + 3);
                Integer imageType = resultTypes.get(imageId);
                if (!Integer.valueOf(25).equals(imageType == null ? null : typeOpcodes.get(imageType))) {
                    throw new IllegalArgumentException(
                            "SPIR-V image query operand must have OpTypeImage");
                }
                requireImageQueryIntegerScalar(resultType, typeOpcodes, integerWidths,
                        opcode == 106 ? "OpImageQueryLevels result" : "OpImageQuerySamples result");
                int[] imageInfo = imageParameters.get(imageType);
                if (opcode == 106 && imageInfo[3] != 0) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageQueryLevels cannot query a multisampled image");
                }
                if (opcode == 107 && imageInfo[3] != 1) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageQuerySamples requires a multisampled image");
                }
            } else if (opcode == 104) { // OpImageQuerySize
                if (count != 4) {
                    throw new IllegalArgumentException("Malformed SPIR-V OpImageQuerySize");
                }
                int resultType = word(code, start, cursor + 1);
                int imageId = word(code, start, cursor + 3);
                Integer imageType = resultTypes.get(imageId);
                if (!Integer.valueOf(25).equals(imageType == null ? null : typeOpcodes.get(imageType))) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageQuerySize operand must have OpTypeImage");
                }
                int[] imageInfo = imageParameters.get(imageType);
                int expectedComponents = imageCoordinateComponents(imageInfo[0]);
                if (expectedComponents <= 0) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageQuerySize does not support this image dimension");
                }
                expectedComponents += imageInfo[2];
                Integer resultComponent = numericComponentType(resultType, typeOpcodes, elementTypes);
                if (resultComponent == null
                        || !Integer.valueOf(21).equals(typeOpcodes.get(resultComponent))
                        || !Integer.valueOf(32).equals(integerWidths.get(resultComponent))) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageQuerySize result must use 32-bit integer components");
                }
                int actualComponents = Integer.valueOf(23).equals(typeOpcodes.get(resultType))
                        ? typeCounts.getOrDefault(resultType, 0) : 1;
                if (actualComponents != expectedComponents) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageQuerySize result component count does not match image Dim and Arrayed");
                }
            } else if (opcode == 100) { // OpImage
                if (count != 4) {
                    throw new IllegalArgumentException("Malformed SPIR-V OpImage");
                }
                int resultType = word(code, start, cursor + 1);
                int sampledImageId = word(code, start, cursor + 3);
                Integer sampledImageType = resultTypes.get(sampledImageId);
                if (!Integer.valueOf(25).equals(typeOpcodes.get(resultType))
                        || !Integer.valueOf(27).equals(sampledImageType == null
                                ? null : typeOpcodes.get(sampledImageType))) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImage requires an image result type and sampled-image operand");
                }
                if (!Integer.valueOf(resultType).equals(
                        sampledImageImageTypes.get(sampledImageType))) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImage result type does not match the sampled image's image type");
                }
            } else if (opcode == 86) { // OpSampledImage
                if (count != 5) {
                    throw new IllegalArgumentException("Malformed SPIR-V OpSampledImage");
                }
                int resultType = word(code, start, cursor + 1);
                int imageId = word(code, start, cursor + 3);
                int samplerId = word(code, start, cursor + 4);
                Integer imageType = resultTypes.get(imageId);
                Integer samplerType = resultTypes.get(samplerId);
                if (!Integer.valueOf(27).equals(typeOpcodes.get(resultType))
                        || !Integer.valueOf(25).equals(imageType == null ? null : typeOpcodes.get(imageType))
                        || !Integer.valueOf(26).equals(samplerType == null ? null : typeOpcodes.get(samplerType))) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpSampledImage requires an image and a sampler object");
                }
                if (!imageType.equals(sampledImageImageTypes.get(resultType))) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpSampledImage image type does not match its result type");
                }
                int[] imageInfo = imageParameters.get(imageType);
                if (imageInfo[0] == 6 || imageInfo[0] == 4173
                        || (imageInfo[0] == 5 && word(code, start, 1) >= 0x00010600)
                        || (imageInfo[4] != 0 && imageInfo[4] != 1)) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpSampledImage requires a compatible sampled image type");
                }
            } else if (opcode == 320) { // OpImageSparseRead
                if (count < 5) {
                    throw new IllegalArgumentException(
                            "Malformed SPIR-V OpImageSparseRead instruction");
                }
                if (!capabilities.contains(41)) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageSparseRead requires SparseResidency capability");
                }

                int resultType = word(code, start, cursor + 1);
                List<Integer> resultMembers = structMembers.get(resultType);
                if (!Integer.valueOf(30).equals(typeOpcodes.get(resultType))
                        || resultMembers == null || resultMembers.size() != 2) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageSparseRead result type must be a two-member OpTypeStruct");
                }
                int residencyType = resultMembers.get(0);
                if (!Integer.valueOf(21).equals(typeOpcodes.get(residencyType))) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageSparseRead residency code must be an integer scalar");
                }
                int texelType = resultMembers.get(1);
                Integer texelComponent = numericComponentType(
                        texelType, typeOpcodes, elementTypes);
                if (texelComponent == null) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageSparseRead texel result must be a scalar or vector numeric type");
                }

                int imageId = word(code, start, cursor + 3);
                int coordinateId = word(code, start, cursor + 4);
                Integer imageType = resultTypes.get(imageId);
                if (!Integer.valueOf(25).equals(
                        imageType == null ? null : typeOpcodes.get(imageType))) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageSparseRead operand must have OpTypeImage");
                }
                int[] imageInfo = imageParameters.get(imageType);
                if (imageInfo[4] != 2 || imageInfo[0] == 6) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageSparseRead requires a storage image that is not SubpassData");
                }
                if (imageInfo[6] == 1) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageSparseRead cannot use a WriteOnly image");
                }
                if (imageInfo[5] == 0 && !capabilities.contains(6)
                        && !capabilities.contains(55)) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageSparseRead with Unknown format requires StorageImageReadWithoutFormat or Kernel");
                }
                int sampledType = imageSampledTypes.get(imageType);
                if (sampledType != 19 && !Integer.valueOf(sampledType).equals(texelComponent)) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageSparseRead texel component type must match the image sampled type");
                }

                int coordinateType = resultTypes.getOrDefault(coordinateId, 0);
                Integer coordinateComponent = numericComponentType(
                        coordinateType, typeOpcodes, elementTypes);
                if (coordinateComponent == null
                        || (!Integer.valueOf(32).equals(integerWidths.get(coordinateComponent))
                                && !isFloat32(coordinateComponent, typeOpcodes, floatWidths))) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageSparseRead coordinate must be a scalar or vector of 32-bit integers or floats");
                }
                int coordinateComponents = Integer.valueOf(23).equals(typeOpcodes.get(coordinateType))
                        ? typeCounts.getOrDefault(coordinateType, 0) : 1;
                int expectedCoordinateComponents = imageCoordinateComponents(imageInfo[0]);
                if (expectedCoordinateComponents > 0) {
                    expectedCoordinateComponents += imageInfo[2];
                    if (coordinateComponents != expectedCoordinateComponents) {
                        throw new IllegalArgumentException(
                                "SPIR-V OpImageSparseRead coordinate component count does not match image Dim and Arrayed");
                    }
                }

                int imageOperandMask = count == 5 ? 0 : word(code, start, cursor + 5);
                validateTexelImageOperands(code, start, cursor, count, 5,
                        opcode, imageOperandMask, imageInfo, moduleVersion, memoryModel,
                        capabilities, resultTypes, typeOpcodes, integerWidths,
                        integerSignedness, elementTypes, structMembers, integerConstants,
                        constantInstructionIds, nullConstantIds);
            } else if (opcode == 98 || opcode == 99) { // OpImageRead / OpImageWrite
                int minimumWords = opcode == 98 ? 5 : 4;
                if (count < minimumWords) {
                    throw new IllegalArgumentException(
                            "Malformed SPIR-V image read/write instruction");
                }
                int imageId = word(code, start, cursor + (opcode == 98 ? 3 : 1));
                int coordinateId = word(code, start, cursor + (opcode == 98 ? 4 : 2));
                Integer imageType = resultTypes.get(imageId);
                if (!Integer.valueOf(25).equals(imageType == null ? null : typeOpcodes.get(imageType))) {
                    throw new IllegalArgumentException(
                            "SPIR-V image read/write operand must have OpTypeImage");
                }
                int[] imageInfo = imageParameters.get(imageType);
                int sampled = imageInfo[4];
                int imageFormat = imageInfo[5];
                if (imageFormat == 0 && imageInfo[0] != 6 && !capabilities.contains(6)
                        && !(opcode == 98 && capabilities.contains(55))
                        && !(opcode == 99 && capabilities.contains(56))) {
                    throw new IllegalArgumentException(
                            "SPIR-V image access with Unknown format requires the matching storage-image capability or Kernel");
                }
                if (sampled != 0 && sampled != 2) {
                    throw new IllegalArgumentException(
                            "SPIR-V image read/write requires Sampled 0 or 2");
                }
                int accessQualifier = imageInfo[6];
                if (opcode == 98 && accessQualifier == 1) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageRead cannot use a WriteOnly image");
                }
                if (opcode == 99 && accessQualifier == 0) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageWrite cannot use a ReadOnly image");
                }
                if (opcode == 99 && imageInfo[0] == 6) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpImageWrite cannot target a SubpassData image");
                }
                int coordinateType = resultTypes.getOrDefault(coordinateId, 0);
                Integer coordinateComponent = numericComponentType(
                        coordinateType, typeOpcodes, elementTypes);
                if (coordinateComponent == null
                        || (!Integer.valueOf(32).equals(integerWidths.get(coordinateComponent))
                                && !isFloat32(coordinateComponent, typeOpcodes, floatWidths))) {
                    throw new IllegalArgumentException(
                            "SPIR-V image coordinate must be a scalar or vector of 32-bit integers or floats");
                }
                int coordinateComponents = Integer.valueOf(23).equals(typeOpcodes.get(coordinateType))
                        ? typeCounts.getOrDefault(coordinateType, 0) : 1;
                int expectedCoordinateComponents = imageCoordinateComponents(imageInfo[0]);
                if (expectedCoordinateComponents > 0) {
                    expectedCoordinateComponents += imageInfo[2];
                    if (coordinateComponents != expectedCoordinateComponents) {
                        throw new IllegalArgumentException(
                                "SPIR-V image coordinate component count does not match image Dim and Arrayed");
                    }
                }
                int maskIndex = opcode == 98 ? 5 : 4;
                int imageOperandMask = count == maskIndex ? 0 : word(code, start, cursor + maskIndex);
                validateTexelImageOperands(code, start, cursor, count, maskIndex,
                        opcode, imageOperandMask, imageInfo, moduleVersion, memoryModel,
                        capabilities, resultTypes, typeOpcodes, integerWidths,
                        integerSignedness, elementTypes, structMembers, integerConstants,
                        constantInstructionIds, nullConstantIds);
                if (opcode == 98) {
                    int resultType = word(code, start, cursor + 1);
                    Integer resultComponent = numericComponentType(
                            resultType, typeOpcodes, elementTypes);
                    if (resultComponent == null) {
                        throw new IllegalArgumentException(
                                "SPIR-V OpImageRead result must be a scalar or vector numeric type");
                    }
                    int sampledType = imageSampledTypes.get(imageType);
                    if (sampledType != 19 && !Integer.valueOf(sampledType).equals(resultComponent)) {
                        throw new IllegalArgumentException(
                                "SPIR-V OpImageRead result component type must match the image sampled type");
                    }
                } else {
                    int texelId = word(code, start, cursor + 3);
                    int texelType = resultTypes.getOrDefault(texelId, 0);
                    Integer texelComponent = numericComponentType(
                            texelType, typeOpcodes, elementTypes);
                    if (texelComponent == null) {
                        throw new IllegalArgumentException(
                                "SPIR-V OpImageWrite texel must be a scalar or vector numeric type");
                    }
                    int sampledType = imageSampledTypes.get(imageType);
                    if (sampledType != 19 && !Integer.valueOf(sampledType).equals(texelComponent)) {
                        throw new IllegalArgumentException(
                                "SPIR-V OpImageWrite texel component type must match the image sampled type");
                    }
                }
            }
            cursor += count;
        }
    }

    private static void validateImageSample(ByteBuffer code, int start, int cursor,
            int count, int opcode, Map<Integer, Integer> resultTypes,
            Map<Integer, Integer> typeOpcodes, Map<Integer, Integer> elementTypes,
            Map<Integer, Integer> typeCounts, Map<Integer, Integer> integerWidths,
            Map<Integer, Integer> floatWidths, Map<Integer, Integer> imageSampledTypes,
            Map<Integer, int[]> imageParameters, Map<Integer, Integer> sampledImageImageTypes,
            Set<Integer> capabilities) {
        boolean dref = opcode == 89 || opcode == 90 || opcode == 93 || opcode == 94;
        boolean projected = opcode >= 91;
        boolean explicit = opcode == 88 || opcode == 90 || opcode == 92 || opcode == 94;
        int maskIndex = dref ? 6 : 5;
        if (count < maskIndex || (explicit && count == maskIndex)) {
            throw new IllegalArgumentException("Malformed SPIR-V OpImageSample instruction");
        }
        Integer sampledImageType = resultTypes.get(word(code, start, cursor + 3));
        if (!Integer.valueOf(27).equals(sampledImageType == null
                ? null : typeOpcodes.get(sampledImageType))) {
            throw new IllegalArgumentException("SPIR-V OpImageSample requires an OpTypeSampledImage operand");
        }
        Integer imageType = sampledImageImageTypes.get(sampledImageType);
        if (imageType == null || !Integer.valueOf(25).equals(typeOpcodes.get(imageType))) {
            throw new IllegalArgumentException("SPIR-V OpImageSample has an invalid image type");
        }
        int[] info = imageParameters.get(imageType);
        int dim = info[0];
        int arrayed = info[2];
        if (dim == 5 || dim == 6 || dim == 4173 || info[3] != 0
                || (info[4] != 0 && info[4] != 1)) {
            throw new IllegalArgumentException("SPIR-V OpImageSample requires a non-buffer, non-subpass, non-multisampled sampled image");
        }
        if (projected && ((dim != 0 && dim != 1 && dim != 2 && dim != 4) || arrayed != 0)) {
            throw new IllegalArgumentException("SPIR-V projected sampling requires a non-arrayed 1D, 2D, 3D, or Rect image");
        }
        int sampledType = imageSampledTypes.get(imageType);
        int coordinateType = resultTypes.getOrDefault(word(code, start, cursor + 4), 0);
        Integer coordinateComponent = numericComponentType(coordinateType, typeOpcodes, elementTypes);
        boolean coordinateIsFloat = coordinateComponent != null
                && isFloat32(coordinateComponent, typeOpcodes, floatWidths);
        boolean coordinateIsKernelInteger = capabilities.contains(6)
                && coordinateComponent != null
                && Integer.valueOf(21).equals(typeOpcodes.get(coordinateComponent))
                && Integer.valueOf(32).equals(integerWidths.get(coordinateComponent))
                && explicit && !projected && !dref;
        if (!coordinateIsFloat && !coordinateIsKernelInteger) {
            throw new IllegalArgumentException("SPIR-V OpImageSample coordinates must use 32-bit floating-point components (or Kernel-compatible integer components)");
        }
        int spatialComponents = imageCoordinateComponents(dim);
        int requiredCoordinates = spatialComponents + (projected ? 1 : arrayed);
        int actualCoordinates = vectorOrScalarComponents(coordinateType, typeOpcodes, typeCounts);
        if (requiredCoordinates <= 0 || actualCoordinates < requiredCoordinates
                || (projected && !Integer.valueOf(23).equals(typeOpcodes.get(coordinateType)))) {
            throw new IllegalArgumentException("SPIR-V OpImageSample coordinate dimension is too small or invalid");
        }
        int resultType = word(code, start, cursor + 1);
        if (dref) {
            if (info[1] != 1) {
                throw new IllegalArgumentException("SPIR-V depth-reference sampling requires a depth image");
            }
            int drefType = resultTypes.getOrDefault(word(code, start, cursor + 5), 0);
            Integer resultComponent = numericComponentType(resultType, typeOpcodes, elementTypes);
            if (!isFloat32(drefType, typeOpcodes, floatWidths)
                    || resultType != sampledType
                    || (resultComponent == null)
                    || (Integer.valueOf(21).equals(typeOpcodes.get(resultComponent))
                            && !Integer.valueOf(32).equals(integerWidths.get(resultComponent)))
                    || (Integer.valueOf(22).equals(typeOpcodes.get(resultComponent))
                            && !Integer.valueOf(32).equals(floatWidths.get(resultComponent)))) {
                throw new IllegalArgumentException("SPIR-V depth-reference sampling requires a 32-bit floating-point Dref and a scalar result matching the sampled type");
            }
        } else {
            Integer resultComponent = numericComponentType(resultType, typeOpcodes, elementTypes);
            if (!Integer.valueOf(23).equals(typeOpcodes.get(resultType))
                    || typeCounts.getOrDefault(resultType, 0) != 4 || resultComponent == null
                    || (sampledType != 19 && !Integer.valueOf(sampledType).equals(resultComponent))) {
                throw new IllegalArgumentException("SPIR-V OpImageSample result must be a four-component vector matching the sampled type");
            }
        }

        int mask = count == maskIndex ? 0 : word(code, start, cursor + maskIndex);
        int lod = 0x2, grad = 0x4, bias = 0x1, constOffset = 0x8, offset = 0x10, minLod = 0x80;
        int allowed = explicit ? (lod | grad | constOffset | offset | minLod)
                : (bias | constOffset | offset | minLod);
        if ((mask & ~allowed) != 0 || (explicit && Integer.bitCount(mask & (lod | grad)) != 1)
                || (!explicit && (mask & (lod | grad)) != 0)
                || ((mask & minLod) != 0 && explicit && (mask & grad) == 0)
                || Integer.bitCount(mask & (constOffset | offset)) > 1) {
            throw new IllegalArgumentException("SPIR-V OpImageSample has invalid Image Operands for its LOD mode");
        }
        if (count > maskIndex && mask == 0) {
            throw new IllegalArgumentException("SPIR-V Image Operands mask must not be None");
        }
        if (count > maskIndex) {
            String[] parameters = SpirvOperandGrammarData.parameters("ImageOperands", mask);
            if (parameters == null) {
                throw new IllegalArgumentException("SPIR-V OpImageSample has unknown Image Operands");
            }
            int payload = maskIndex + 1;
            for (String parameter : parameters) {
                if (!"Id".equals(SpirvOperandGrammarData.category(parameter))) {
                    throw new IllegalArgumentException("Unsupported SPIR-V sampling operand parameter " + parameter);
                }
                requireOperands(count, payload + 1, opcode);
                payload++;
            }
            if (count != payload) {
                throw new IllegalArgumentException("Malformed SPIR-V OpImageSample Image Operands");
            }
            if ((mask & (bias | lod | minLod)) != 0) {
                if (dim > 3) {
                    throw new IllegalArgumentException("SPIR-V Bias, Lod, and MinLod require a 1D, 2D, 3D, or Cube image");
                }
                int bit = (mask & bias) != 0 ? bias : (mask & lod) != 0 ? lod : minLod;
                int id = imageOperandId(code, start, cursor, maskIndex, mask, bit);
                int type = resultTypes.getOrDefault(id, 0);
                if (!isFloat32(type, typeOpcodes, floatWidths)) {
                    throw new IllegalArgumentException("SPIR-V Bias, Lod, and MinLod operands must be 32-bit floating-point scalars");
                }
            }
            if ((mask & grad) != 0) {
                int dx = imageOperandIdAt(code, start, cursor, maskIndex, mask, grad, 0);
                int dy = imageOperandIdAt(code, start, cursor, maskIndex, mask, grad, 1);
                int dxType = resultTypes.getOrDefault(dx, 0);
                int dyType = resultTypes.getOrDefault(dy, 0);
                Integer dxComponent = numericComponentType(dxType, typeOpcodes, elementTypes);
                Integer dyComponent = numericComponentType(dyType, typeOpcodes, elementTypes);
                int expectedGradComponents = actualCoordinates - arrayed;
                if (dxComponent == null || dyComponent == null
                        || !isFloat32(dxComponent, typeOpcodes, floatWidths)
                        || !isFloat32(dyComponent, typeOpcodes, floatWidths)
                        || vectorOrScalarComponents(dxType, typeOpcodes, typeCounts) != expectedGradComponents
                        || vectorOrScalarComponents(dyType, typeOpcodes, typeCounts) != expectedGradComponents) {
                    throw new IllegalArgumentException("SPIR-V Grad operands must be 32-bit floating-point values matching coordinate dimensions");
                }
            }
            if ((mask & (constOffset | offset)) != 0) {
                int bit = (mask & constOffset) != 0 ? constOffset : offset;
                int offsetId = imageOperandId(code, start, cursor, maskIndex, mask, bit);
                int offsetType = resultTypes.getOrDefault(offsetId, 0);
                Integer component = numericComponentType(offsetType, typeOpcodes, elementTypes);
                if (component == null || !Integer.valueOf(21).equals(typeOpcodes.get(component))
                        || !Integer.valueOf(32).equals(integerWidths.get(component))
                        || vectorOrScalarComponents(offsetType, typeOpcodes, typeCounts) != actualCoordinates - arrayed
                        || dim == 3) {
                    throw new IllegalArgumentException("SPIR-V image sampling offsets must be 32-bit integer values matching spatial dimensions and cannot be used with Cube images");
                }
            }
            if ((mask & offset) != 0 && !capabilities.contains(25)) {
                throw new IllegalArgumentException("SPIR-V Offset image operand requires the ImageGatherExtended capability");
            }
            if ((mask & minLod) != 0 && !capabilities.contains(42)) {
                throw new IllegalArgumentException("SPIR-V MinLod image operand requires the MinLod capability");
            }
        }
    }

    private static int imageOperandIdAt(ByteBuffer code, int start, int cursor,
            int maskIndex, int mask, int requestedBit, int componentIndex) {
        String[] whole = SpirvOperandGrammarData.parameters("ImageOperands", mask);
        if (whole == null) throw new IllegalArgumentException("Unknown SPIR-V Image Operands mask");
        int wordIndex = maskIndex + 1;
        for (int bitIndex = 0; bitIndex < 31; bitIndex++) {
            int flag = 1 << bitIndex;
            if ((mask & flag) == 0) continue;
            String[] operands = SpirvOperandGrammarData.parameters("ImageOperands", flag);
            if (flag == requestedBit) {
                if (operands == null || componentIndex < 0 || componentIndex >= operands.length) {
                    throw new IllegalArgumentException("Invalid SPIR-V image operand component");
                }
                return word(code, start, cursor + wordIndex + componentIndex);
            }
            if (operands != null) wordIndex += operands.length;
        }
        throw new IllegalArgumentException("Missing SPIR-V image operand " + requestedBit);
    }

    private static int vectorOrScalarComponents(int typeId,
            Map<Integer, Integer> typeOpcodes, Map<Integer, Integer> typeCounts) {
        return Integer.valueOf(23).equals(typeOpcodes.get(typeId))
                ? typeCounts.getOrDefault(typeId, 0) : 1;
    }

    private static void requireImageQueryIntegerScalar(int typeId,
            Map<Integer, Integer> typeOpcodes, Map<Integer, Integer> integerWidths,
            String description) {
        if (!Integer.valueOf(21).equals(typeOpcodes.get(typeId))
                || !Integer.valueOf(32).equals(integerWidths.get(typeId))) {
            throw new IllegalArgumentException(
                    "SPIR-V " + description + " must be a 32-bit integer scalar");
        }
    }

    private static void validateImageQuerySizeResult(int resultType, int[] imageInfo,
            Map<Integer, Integer> typeOpcodes, Map<Integer, Integer> typeCounts,
            Map<Integer, Integer> integerWidths, Map<Integer, Integer> elementTypes) {
        int expectedComponents = imageCoordinateComponents(imageInfo[0]);
        if (expectedComponents <= 0) {
            throw new IllegalArgumentException(
                    "SPIR-V image size query does not support this image dimension");
        }
        expectedComponents += imageInfo[2];
        Integer resultComponent = numericComponentType(resultType, typeOpcodes, elementTypes);
        if (resultComponent == null
                || !Integer.valueOf(21).equals(typeOpcodes.get(resultComponent))
                || !Integer.valueOf(32).equals(integerWidths.get(resultComponent))) {
            throw new IllegalArgumentException(
                    "SPIR-V image size query result must use 32-bit integer components");
        }
        int actualComponents = Integer.valueOf(23).equals(typeOpcodes.get(resultType))
                ? typeCounts.getOrDefault(resultType, 0) : 1;
        if (actualComponents != expectedComponents) {
            throw new IllegalArgumentException(
                    "SPIR-V image size query result component count does not match image Dim and Arrayed");
        }
    }

    private static int imageCoordinateComponents(int dim) {
        return switch (dim) {
            case 0, 5 -> 1; // 1D, Buffer
            case 1, 4, 6 -> 2; // 2D, Rect, SubpassData
            case 2, 3 -> 3; // 3D, Cube
            default -> -1; // Extension dimensions need extension-specific rules.
        };
    }

    private static void validateImageOffsetOperand(ByteBuffer code, int start,
            int cursor, int maskIndex, int mask, int[] imageInfo,
            Map<Integer, Integer> resultTypes, Map<Integer, Integer> typeOpcodes,
            Map<Integer, Integer> typeCounts, Map<Integer, Integer> integerWidths,
            Map<Integer, Integer> elementTypes, int operandBit) {
        int dim = imageInfo[0];
        int spatialComponents = imageCoordinateComponents(dim);
        if (spatialComponents <= 0 || dim == 3 || dim == 6 || dim == 4173) {
            throw new IllegalArgumentException(
                    "SPIR-V image offsets are not valid for this image dimension");
        }
        int offsetId = imageOperandId(code, start, cursor, maskIndex, mask, operandBit);
        int offsetType = resultTypes.getOrDefault(offsetId, 0);
        Integer componentType = numericComponentType(offsetType, typeOpcodes, elementTypes);
        if (componentType == null
                || !Integer.valueOf(21).equals(typeOpcodes.get(componentType))
                || !Integer.valueOf(32).equals(integerWidths.get(componentType))
                || vectorOrScalarComponents(offsetType, typeOpcodes, typeCounts)
                        != spatialComponents) {
            throw new IllegalArgumentException(
                    "SPIR-V image offset must be a 32-bit integer scalar or vector matching spatial dimensions");
        }
    }

    private static void validateConstOffsetsOperand(ByteBuffer code, int start,
            int cursor, int maskIndex, int mask, int[] imageInfo,
            Map<Integer, Integer> resultTypes, Map<Integer, Integer> typeOpcodes,
            Map<Integer, Integer> elementTypes, Map<Integer, Integer> typeCounts,
            Map<Integer, Integer> integerWidths, Set<Integer> constantInstructionIds,
            Map<Integer, BigInteger> arrayLengths,
            Map<Integer, List<Integer>> compositeConstantConstituents,
            Set<Integer> nullConstantIds) {
        if (imageInfo[0] == 3) {
            throw new IllegalArgumentException(
                    "SPIR-V ConstOffsets is not valid for Cube images");
        }
        int offsetsId = imageOperandId(code, start, cursor, maskIndex, mask, 0x20);
        if (!constantInstructionIds.contains(offsetsId)) {
            throw new IllegalArgumentException(
                    "SPIR-V ConstOffsets must reference a constant instruction");
        }
        int arrayType = resultTypes.getOrDefault(offsetsId, 0);
        if (!Integer.valueOf(28).equals(typeOpcodes.get(arrayType))
                || !BigInteger.valueOf(4).equals(arrayLengths.get(arrayType))) {
            throw new IllegalArgumentException(
                    "SPIR-V ConstOffsets must be an array of exactly four elements");
        }
        int vectorType = elementTypes.getOrDefault(arrayType, 0);
        if (!Integer.valueOf(23).equals(typeOpcodes.get(vectorType))
                || !Integer.valueOf(2).equals(typeCounts.get(vectorType))) {
            throw new IllegalArgumentException(
                    "SPIR-V ConstOffsets elements must be two-component integer vectors");
        }
        int scalarType = elementTypes.getOrDefault(vectorType, 0);
        if (!Integer.valueOf(21).equals(typeOpcodes.get(scalarType))
                || !Integer.valueOf(32).equals(integerWidths.get(scalarType))) {
            throw new IllegalArgumentException(
                    "SPIR-V ConstOffsets elements must contain 32-bit integers");
        }

        // OpConstantNull is also a constant instruction and denotes an
        // all-zero aggregate, so it needs no explicit constituent list.
        if (nullConstantIds.contains(offsetsId)) return;

        List<Integer> offsets = compositeConstantConstituents.get(offsetsId);
        if (offsets == null || offsets.size() != 4) {
            throw new IllegalArgumentException(
                    "SPIR-V ConstOffsets must be a composite constant with four offsets");
        }
        for (int vectorId : offsets) {
            if (!constantInstructionIds.contains(vectorId)
                    || !Integer.valueOf(vectorType).equals(resultTypes.get(vectorId))) {
                throw new IllegalArgumentException(
                        "SPIR-V ConstOffsets array constituents must be constant vec2<int32> values");
            }
            if (nullConstantIds.contains(vectorId)) continue;
            List<Integer> components = compositeConstantConstituents.get(vectorId);
            if (components == null || components.size() != 2) {
                throw new IllegalArgumentException(
                        "SPIR-V ConstOffsets vectors must contain exactly two constant components");
            }
            for (int componentId : components) {
                if (!constantInstructionIds.contains(componentId)
                        || !Integer.valueOf(scalarType).equals(resultTypes.get(componentId))) {
                    throw new IllegalArgumentException(
                            "SPIR-V ConstOffsets vector components must be 32-bit integer constants");
                }
            }
        }
    }

    private static void validateGatherImageOperands(int mask) {
        int allowed = 0x1 | 0x2 | 0x8 | 0x10 | 0x20;
        if (mask == 0 || (mask & ~allowed) != 0
                || Integer.bitCount(mask & (0x8 | 0x10 | 0x20)) > 1) {
            throw new IllegalArgumentException("SPIR-V image gather has invalid Image Operands");
        }
    }

    private static void validateFetchImageOperands(ByteBuffer code, int start,
            int cursor, int count, int maskIndex, int mask, int[] imageInfo,
            Map<Integer, Integer> resultTypes, Map<Integer, Integer> typeOpcodes,
            Map<Integer, Integer> integerWidths, Map<Integer, Integer> typeCounts,
            Map<Integer, Integer> elementTypes) {
        if (count == maskIndex) {
            if (imageInfo[3] != 0) throw new IllegalArgumentException(
                    "Multisampled SPIR-V OpImageFetch requires the Sample image operand");
            return;
        }
        int lod = 0x2, constOffset = 0x8, offset = 0x10, sample = 0x40;
        int allowed = lod | constOffset | offset | sample;
        if (mask == 0 || (mask & ~allowed) != 0
                || Integer.bitCount(mask & (constOffset | offset)) > 1) {
            throw new IllegalArgumentException("SPIR-V OpImageFetch has invalid Image Operands");
        }
        if (((mask & sample) != 0) != (imageInfo[3] == 1)) {
            throw new IllegalArgumentException("SPIR-V OpImageFetch Sample operand must be present exactly for multisampled images");
        }
        if ((mask & lod) != 0 && imageInfo[3] != 0) {
            throw new IllegalArgumentException("SPIR-V OpImageFetch Lod is not valid for multisampled images");
        }
        if ((mask & (constOffset | offset)) != 0) {
            validateImageOffsetOperand(code, start, cursor, maskIndex, mask,
                    imageInfo, resultTypes, typeOpcodes, typeCounts,
                    integerWidths, elementTypes,
                    (mask & constOffset) != 0 ? constOffset : offset);
        }
        if ((mask & sample) != 0) {
            int sampleId = imageOperandId(code, start, cursor, maskIndex, mask, sample);
            Integer sampleType = resultTypes.get(sampleId);
            if (sampleType == null || !Integer.valueOf(21).equals(typeOpcodes.get(sampleType))
                    || !Integer.valueOf(32).equals(integerWidths.get(sampleType))) {
                throw new IllegalArgumentException("SPIR-V OpImageFetch Sample operand must be a 32-bit integer scalar");
            }
        }
    }


    private static void validateModuleEnumerantCapabilities(ByteBuffer code, int start,
            int words, Set<Integer> capabilities) {
        for (int cursor = 5; cursor < words;) {
            int header = word(code, start, cursor);
            int count = header >>> 16;
            int opcode = header & 0xffff;
            switch (opcode) {
                case 14 -> {
                    requireOperands(count, 3, opcode);
                    validateEnumerantCapabilities("AddressingModel",
                            word(code, start, cursor + 1), capabilities);
                    validateEnumerantCapabilities("MemoryModel",
                            word(code, start, cursor + 2), capabilities);
                }
                case 15 -> {
                    requireOperands(count, 4, opcode);
                    validateEnumerantCapabilities("ExecutionModel",
                            word(code, start, cursor + 1), capabilities);
                }
                case 16, 331 -> {
                    requireOperands(count, 4, opcode);
                    validateEnumerantCapabilities("ExecutionMode",
                            word(code, start, cursor + 2), capabilities);
                }
                case 54 -> {
                    requireOperands(count, 5, opcode);
                    validateBitEnumCapabilities("FunctionControl",
                            word(code, start, cursor + 3), capabilities);
                }
                case 246 -> {
                    requireOperands(count, 4, opcode);
                    validateBitEnumCapabilities("LoopControl",
                            word(code, start, cursor + 3), capabilities);
                }
                default -> { }
            }
            cursor += count;
        }
    }

    private static void validateMemorySemanticsCapabilities(ByteBuffer code, int start,
            int words, Map<Integer, BigInteger> integerConstants,
            Map<Integer, Integer> constantTypes, Map<Integer, Integer> integerWidths,
            Set<Integer> specializationConstantIds, Set<Integer> capabilities) {
        for (int cursor = 5; cursor < words;) {
            int header = word(code, start, cursor);
            int count = header >>> 16;
            int opcode = header & 0xffff;
            // OpTypeCooperativeMatrixKHR has an IdScope operand, but that
            // operand is not a memory-operation scope and is not constrained
            // by the generic memory Scope enumerant validation.
            if (opcode == 4456) {
                cursor += count;
                continue;
            }
            int[] scopeIndices = SpirvOperandGrammarData.instructionIdOperandIndices(
                    opcode, "IdScope");
            int[] semanticsIndices = SpirvOperandGrammarData.instructionIdOperandIndices(
                    opcode, "IdMemorySemantics");
            for (int index : scopeIndices) {
                BigInteger scope = requireIntegerConstantOperand(code, start, cursor,
                        count, opcode, index, "scope", integerConstants,
                        constantTypes, integerWidths, specializationConstantIds);
                if (scope == null) {
                    continue;
                }
                if (scope.signum() < 0 || scope.bitLength() > 31) {
                    throw new IllegalArgumentException(
                            "SPIR-V scope operand must be a non-negative 32-bit integer constant");
                }
                if (SpirvOperandGrammarData.parameters("Scope", scope.intValue()) == null) {
                    throw new IllegalArgumentException(
                            "Unknown SPIR-V Scope enumerant " + scope);
                }
                validateEnumerantCapabilities("Scope", scope.intValue(), capabilities);
            }
            for (int index : semanticsIndices) {
                BigInteger semantics = requireIntegerConstantOperand(code, start, cursor,
                        count, opcode, index, "memory semantics", integerConstants,
                        constantTypes, integerWidths, specializationConstantIds);
                if (semantics == null) {
                    continue;
                }
                if (semantics.signum() < 0 || semantics.bitLength() > 31) {
                    throw new IllegalArgumentException(
                            "SPIR-V memory semantics operand must be a 32-bit integer constant");
                }
                validateBitEnumCapabilities("MemorySemantics", semantics.intValue(), capabilities);
            }
            cursor += count;
        }
    }

    private static BigInteger requireIntegerConstantOperand(ByteBuffer code, int start,
            int cursor, int count, int opcode, int index, String operandName,
            Map<Integer, BigInteger> integerConstants, Map<Integer, Integer> constantTypes,
            Map<Integer, Integer> integerWidths, Set<Integer> specializationConstantIds) {
        if (count <= index) {
            throw new IllegalArgumentException(
                    "Malformed SPIR-V " + operandName + " instruction " + opcode);
        }
        int id = word(code, start, cursor + index);
        BigInteger value = integerConstants.get(id);
        Integer typeId = constantTypes.get(id);
        Integer width = integerWidths.get(typeId);
        if (width == null || width != 32
                || (value == null && !specializationConstantIds.contains(id))) {
            throw new IllegalArgumentException(
                    "SPIR-V " + operandName + " operand must reference a 32-bit integer constant");
        }
        // Specialization constants can change after validation. Match SPIRV-Tools:
        // validate their scalar type, but do not validate their default mask value.
        return value;
    }

    private static void validateMemoryAccessCapabilities(ByteBuffer code, int start,
            int words, Map<Integer, Integer> resultTypes, Map<Integer, Integer> typeOpcodes,
            Map<Integer, Integer> pointerPointeeTypes, Set<Integer> constantInstructionIds,
            Map<Integer, BigInteger> integerConstants,
            Map<Integer, Integer> constantTypes, Map<Integer, Integer> integerWidths,
            Set<Integer> specializationConstantIds, Set<Integer> capabilities,
            List<Integer> references, int bound) {
        for (int cursor = 5; cursor < words;) {
            int header = word(code, start, cursor);
            int count = header >>> 16;
            int opcode = header & 0xffff;
            if (opcode == 4456) { // OpTypeCooperativeMatrixKHR
                if (count != 7) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpTypeCooperativeMatrixKHR must have component type, scope, rows, columns, and use operands");
                }
                BigInteger scope = requireIntegerConstantOperand(code, start, cursor,
                        count, opcode, 3, "Cooperative Matrix scope",
                        integerConstants, constantTypes, integerWidths, specializationConstantIds);
                BigInteger rows = requireIntegerConstantOperand(code, start, cursor,
                        count, opcode, 4, "Cooperative Matrix rows",
                        integerConstants, constantTypes, integerWidths, specializationConstantIds);
                BigInteger columns = requireIntegerConstantOperand(code, start, cursor,
                        count, opcode, 5, "Cooperative Matrix columns",
                        integerConstants, constantTypes, integerWidths, specializationConstantIds);
                BigInteger use = requireIntegerConstantOperand(code, start, cursor,
                        count, opcode, 6, "Cooperative Matrix use",
                        integerConstants, constantTypes, integerWidths, specializationConstantIds);
                if ((rows != null && rows.signum() <= 0)
                        || (columns != null && columns.signum() <= 0)) {
                    throw new IllegalArgumentException(
                            "SPIR-V Cooperative Matrix rows and columns must be positive");
                }
                if (scope != null && (scope.signum() < 0 || scope.bitLength() > 31)) {
                    throw new IllegalArgumentException(
                            "SPIR-V Cooperative Matrix scope must be a non-negative 32-bit integer");
                }
                if (!capabilities.contains(6022)) {
                    throw new IllegalArgumentException(
                            "SPIR-V OpTypeCooperativeMatrixKHR requires the CooperativeMatrixKHR capability");
                }
                if (use != null && (use.signum() < 0
                        || use.compareTo(BigInteger.valueOf(2)) > 0)) {
                    throw new IllegalArgumentException(
                            "SPIR-V Cooperative Matrix use must be MatrixAKHR, MatrixBKHR, or MatrixAccumulatorKHR");
                }
            }
            int[] maskIndices = switch (opcode) {
                // These instructions have a second optional mask after parameters
                // belonging to the first mask, so its position is data-dependent.
                case 63 -> new int[] { 3, -1 }; // OpCopyMemory
                case 64 -> new int[] { 4, -1 }; // OpCopyMemorySized
                case 4434 -> new int[] { 10, -1 }; // OpUntypedGroupAsyncCopyKHR
                // The optional stride must precede MemoryAccess, as required by
                // the SPIR-V grammar for these instructions.
                case 4457 -> new int[] { 6 }; // OpCooperativeMatrixLoadKHR
                case 4458 -> new int[] { 5 }; // OpCooperativeMatrixStoreKHR
                default -> SpirvOperandGrammarData.instructionMemoryAccessOperandIndices(opcode);
            };
            if (opcode == 4457 || opcode == 4458) {
                int pointerIndex = opcode == 4457 ? 3 : 1;
                int pointerId = word(code, start, cursor + pointerIndex);
                Integer pointerType = resultTypes.get(pointerId);
                Integer pointeeType = pointerType == null ? null : pointerPointeeTypes.get(pointerType);
                Integer pointeeOpcode = pointeeType == null ? null : typeOpcodes.get(pointeeType);
                if (pointerType == null || !Integer.valueOf(32).equals(typeOpcodes.get(pointerType))
                        || pointeeOpcode == null
                        || (pointeeOpcode != 21 && pointeeOpcode != 22 && pointeeOpcode != 23)) {
                    throw new IllegalArgumentException(
                            "SPIR-V Cooperative Matrix Pointer must point to a scalar or vector type");
                }
                if (capabilities.contains(1) && !pointerTraversesArray(
                        code, start, words, word(code, start, cursor + pointerIndex),
                        resultTypes, pointerPointeeTypes, typeOpcodes, structMembers, integerConstants)) {
                    throw new IllegalArgumentException(
                            "SPIR-V Shader cooperative matrix Load/Store pointer must point into an array");
                }

                int matrixType = opcode == 4457
                        ? word(code, start, cursor + 1)
                        : resultTypes.getOrDefault(word(code, start, cursor + 2), 0);
                if (!Integer.valueOf(4456).equals(typeOpcodes.get(matrixType))) {
                    throw new IllegalArgumentException(
                            opcode == 4457
                                    ? "SPIR-V Cooperative Matrix Load result type must be OpTypeCooperativeMatrixKHR"
                                    : "SPIR-V Cooperative Matrix Store object must have OpTypeCooperativeMatrixKHR");
                }

                int layoutIndex = opcode == 4457 ? 4 : 3;
                int layoutId = word(code, start, cursor + layoutIndex);
                Integer layoutType = constantTypes.get(layoutId);
                if (!constantInstructionIds.contains(layoutId)
                        || layoutType == null
                        || !Integer.valueOf(21).equals(typeOpcodes.get(layoutType))
                        || !Integer.valueOf(32).equals(integerWidths.get(layoutType))) {
                    throw new IllegalArgumentException(
                            "SPIR-V Cooperative Matrix MemoryLayout must be a 32-bit integer constant");
                }
                BigInteger layout = integerConstants.get(layoutId);
                if (layout == null || (layout.signum() < 0
                        || layout.compareTo(BigInteger.ONE) > 0)) {
                    throw new IllegalArgumentException(
                            "Unknown SPIR-V Cooperative Matrix MemoryLayout enumerant " + layout);
                }

                int strideIndex = opcode == 4457 ? 5 : 4;
                if (count <= strideIndex) {
                    throw new IllegalArgumentException(
                            "SPIR-V Cooperative Matrix MemoryLayout requires a Stride operand");
                }
                {
                    int strideId = word(code, start, cursor + strideIndex);
                    Integer strideType = resultTypes.get(strideId);
                    if (strideType == null
                            || !Integer.valueOf(21).equals(typeOpcodes.get(strideType))
                            || !Integer.valueOf(32).equals(integerWidths.get(strideType))) {
                        throw new IllegalArgumentException(
                                "SPIR-V Cooperative Matrix Stride must have a 32-bit integer scalar type");
                    }
                    BigInteger stride = integerConstants.get(strideId);
                    if (stride != null && (opcode == 4458
                            ? stride.signum() <= 0 : stride.signum() < 0)) {
                        throw new IllegalArgumentException(opcode == 4458
                                ? "SPIR-V Cooperative Matrix Store Stride must be greater than zero"
                                : "SPIR-V Cooperative Matrix Load Stride must not be negative");
                    }
                }
            }

            int nextMaskIndex = -1;
            for (int i = 0; i < maskIndices.length; i++) {
                int maskIndex = maskIndices[i] == -1 ? nextMaskIndex : maskIndices[i];
                if (maskIndex < 0 || count <= maskIndex) {
                    if (opcode == 5367 || opcode == 5368) {
                        throw new IllegalArgumentException(
                                "Malformed SPIR-V MemoryAccess instruction " + opcode);
                    }
                    continue;
                }
                nextMaskIndex = validateMemoryAccessMask(code, start, cursor, count, opcode,
                        maskIndex, capabilities, integerConstants, constantTypes,
                        integerWidths, specializationConstantIds, references, bound);
                if ((opcode == 4457 || opcode == 4458) && count != nextMaskIndex) {
                    throw new IllegalArgumentException(
                            "Malformed SPIR-V Cooperative Matrix MemoryAccess operand count");
                }
            }
            cursor += count;
        }
    }

    private static boolean pointerTraversesArray(ByteBuffer code, int start, int words,
            int pointerId, Map<Integer, Integer> resultTypes,
            Map<Integer, Integer> pointerPointeeTypes, Map<Integer, Integer> typeOpcodes,
            Map<Integer, List<Integer>> structMembers,
            Map<Integer, BigInteger> integerConstants) {
        Map<Integer, Integer> definitionOffsets = new HashMap<>();
        for (int cursor = 5; cursor < words;) {
            int header = word(code, start, cursor);
            int count = header >>> 16;
            int opcode = header & 0xffff;
            if ((opcode == 59 || opcode == 65 || opcode == 66 || opcode == 67 || opcode == 70)
                    && count >= (opcode == 59 ? 4 : 4)) {
                int resultId = word(code, start, cursor + 2);
                definitionOffsets.put(resultId, cursor);
            }
            cursor += count;
        }
        return pointerTraversesArray(code, start, pointerId, definitionOffsets,
                resultTypes, pointerPointeeTypes, typeOpcodes, structMembers,
                integerConstants, new HashSet<>());
    }

    private static boolean pointerTraversesArray(ByteBuffer code, int start, int pointerId,
            Map<Integer, Integer> definitionOffsets, Map<Integer, Integer> resultTypes,
            Map<Integer, Integer> pointerPointeeTypes, Map<Integer, Integer> typeOpcodes,
            Map<Integer, List<Integer>> structMembers, Map<Integer, BigInteger> integerConstants,
            Set<Integer> visited) {
        if (!visited.add(pointerId)) return false;
        Integer offset = definitionOffsets.get(pointerId);
        if (offset == null) return false;
        int header = word(code, start, offset);
        int opcode = header & 0xffff;
        int count = header >>> 16;
        if (opcode == 59) {
            Integer pointerType = resultTypes.get(pointerId);
            Integer pointee = pointerType == null ? null : pointerPointeeTypes.get(pointerType);
            Integer pointeeOpcode = pointee == null ? null : typeOpcodes.get(pointee);
            return pointeeOpcode != null && (pointeeOpcode == 28 || pointeeOpcode == 29);
        }
        if (opcode != 65 && opcode != 66 && opcode != 67 && opcode != 70) return false;

        int baseId = word(code, start, offset + 3);
        Integer basePointerType = resultTypes.get(baseId);
        Integer currentType = basePointerType == null ? null : pointerPointeeTypes.get(basePointerType);
        if (currentType == null) return false;
        boolean traversedArray = pointerTraversesArray(code, start, baseId, definitionOffsets,
                resultTypes, pointerPointeeTypes, typeOpcodes, structMembers,
                integerConstants, visited);

        // PtrAccessChain's Element operand performs pointer arithmetic but does not
        // itself select a member of the pointee type.
        int firstIndex = opcode == 67 || opcode == 70 ? 5 : 4;
        for (int index = firstIndex; index < count; index++) {
            Integer currentOpcode = typeOpcodes.get(currentType);
            if (currentOpcode == null) return false;
            int indexId = word(code, start, offset + index);
            if (currentOpcode == 28 || currentOpcode == 29) {
                traversedArray = true;
                currentType = currentOpcode == 28 ? typeElementType(code, start, currentType,
                        typeOpcodes, resultTypes) : typeElementType(code, start, currentType,
                        typeOpcodes, resultTypes);
            } else if (currentOpcode == 30) {
                BigInteger member = integerConstants.get(indexId);
                List<Integer> members = structMembers.get(currentType);
                if (member == null || member.signum() < 0 || member.bitLength() > 31
                        || members == null || member.intValue() >= members.size()) return false;
                currentType = members.get(member.intValue());
            } else if (currentOpcode == 23 || currentOpcode == 24) {
                Integer element = typeElementType(code, start, currentType, typeOpcodes, resultTypes);
                if (element == null) return false;
                currentType = element;
            } else {
                return false;
            }
        }
        return traversedArray;
    }

    private static Integer typeElementType(ByteBuffer code, int start, int typeId,
            Map<Integer, Integer> typeOpcodes, Map<Integer, Integer> resultTypes) {
        // Type declarations are scanned from the module so this helper also works
        // for vectors, matrices, fixed arrays, and runtime arrays.
        Integer result = null;
        // The caller's type table records the opcode; find the declaration's first
        // type operand without relying on declaration order.
        for (int cursor = 5; cursor < code.limit() / Integer.BYTES; ) {
            int header = word(code, start, cursor);
            int count = header >>> 16;
            int opcode = header & 0xffff;
            if ((opcode == 23 || opcode == 24 || opcode == 28 || opcode == 29)
                    && count >= 3 && word(code, start, cursor + 1) == typeId) {
                result = word(code, start, cursor + 2);
                break;
            }
            cursor += count;
        }
        return result;
    }

    private static int validateMemoryAccessMask(ByteBuffer code, int start, int cursor,
            int count, int opcode, int maskIndex, Set<Integer> capabilities,
            Map<Integer, BigInteger> integerConstants, Map<Integer, Integer> constantTypes,
            Map<Integer, Integer> integerWidths, Set<Integer> specializationConstantIds,
            List<Integer> references, int bound) {
        int mask = word(code, start, cursor + maskIndex);
        validateBitEnumCapabilities("MemoryAccess", mask, capabilities);
        int parameterIndex = maskIndex + 1;
        if (mask == 0) return parameterIndex;
        int remaining = mask;
        while (remaining != 0) {
            int flag = Integer.lowestOneBit(remaining);
            String[] parameters = SpirvOperandGrammarData.parameters("MemoryAccess", flag);
            if (parameters == null) {
                throw new IllegalArgumentException(
                        "Unknown SPIR-V MemoryAccess flag " + flag);
            }
            for (String parameter : parameters) {
                if (count <= parameterIndex) {
                    throw new IllegalArgumentException(
                            "Malformed SPIR-V MemoryAccess parameters for instruction " + opcode);
                }
                if ("IdScope".equals(parameter)) {
                    BigInteger scope = requireIntegerConstantOperand(code, start, cursor,
                            count, opcode, parameterIndex, "MemoryAccess scope",
                            integerConstants, constantTypes, integerWidths,
                            specializationConstantIds);
                    if (scope != null) {
                        if (scope.signum() < 0 || scope.bitLength() > 31
                                || SpirvOperandGrammarData.parameters(
                                        "Scope", scope.intValue()) == null) {
                            throw new IllegalArgumentException(
                                    "Unknown SPIR-V MemoryAccess Scope enumerant " + scope);
                        }
                        validateEnumerantCapabilities("Scope", scope.intValue(), capabilities);
                    }
                } else if ("IdRef".equals(parameter)) {
                    addId(references, word(code, start, cursor + parameterIndex),
                            bound, "MemoryAccess parameter", opcode);
                } else if ("LiteralInteger".equals(parameter)) {
                    int literal = word(code, start, cursor + parameterIndex);
                    if (flag == 2 && Integer.bitCount(literal) != 1) {
                        throw new IllegalArgumentException(
                                "SPIR-V MemoryAccess Aligned operand must be a nonzero power of two");
                    }
                } else {
                    throw new IllegalArgumentException(
                            "Unsupported SPIR-V MemoryAccess parameter kind " + parameter);
                }
                parameterIndex++;
            }
            remaining &= ~flag;
        }
        return parameterIndex;
    }

    private static void validateBitEnumCapabilities(String kind, int mask,
            Set<Integer> capabilities) {
        if (mask == 0) {
            if (SpirvOperandGrammarData.parameters(kind, 0) == null) {
                throw new IllegalArgumentException(
                        "Unknown SPIR-V " + kind + " zero enumerant");
            }
            return;
        }
        int remaining = mask;
        while (remaining != 0) {
            int flag = Integer.lowestOneBit(remaining);
            if (SpirvOperandGrammarData.parameters(kind, flag) == null) {
                throw new IllegalArgumentException(
                        "Unknown SPIR-V " + kind + " flag " + flag);
            }
            validateEnumerantCapabilities(kind, flag, capabilities);
            remaining &= ~flag;
        }
    }

    private static void validateEnumerantCapabilities(String kind, int value,
            Set<Integer> capabilities) {
        for (int required : SpirvOperandGrammarData.enumerantCapabilities(kind, value)) {
            if (!hasCapability(capabilities, required)) {
                throw new IllegalArgumentException(
                        "SPIR-V " + kind + " enumerant " + value
                                + " requires capability " + required);
            }
        }
    }

    private static void validateImageOperandCapabilities(ByteBuffer code, int start,
            int cursor, int count, int opcode, Set<Integer> capabilities) {
        int maskIndex = switch (opcode) {
            case 87, 88, 91, 92, 98, 320 -> 5;
            case 89, 90, 93, 94, 96, 97 -> 6;
            case 99 -> 4;
            default -> -1;
        };
        if (maskIndex < 0 || count <= maskIndex) return;
        int remaining = word(code, start, cursor + maskIndex);
        while (remaining != 0) {
            int flag = Integer.lowestOneBit(remaining);
            for (int required : SpirvOperandGrammarData.enumerantCapabilities("ImageOperands", flag)) {
                if (!hasCapability(capabilities, required)) {
                    throw new IllegalArgumentException(
                            "SPIR-V Image Operands flag " + flag
                                    + " requires capability " + required);
                }
            }
            remaining &= ~flag;
        }
    }

    private static boolean hasCapability(Set<Integer> declaredCapabilities, int required) {
        List<Integer> pending = new ArrayList<>(declaredCapabilities);
        Set<Integer> visited = new HashSet<>();
        for (int index = 0; index < pending.size(); index++) {
            int capability = pending.get(index);
            if (capability == required) return true;
            if (!visited.add(capability)) continue;
            for (int dependency : SpirvOperandGrammarData.capabilityDependencies(capability)) {
                pending.add(dependency);
            }
        }
        return false;
    }

    private static void validateTexelImageOperands(ByteBuffer code, int start,
            int cursor, int count, int maskIndex, int opcode, int mask,
            int[] imageInfo, int moduleVersion, int memoryModel,
            Set<Integer> capabilities, Map<Integer, Integer> resultTypes,
            Map<Integer, Integer> typeOpcodes, Map<Integer, Integer> integerWidths,
            Map<Integer, Integer> integerSignedness, Map<Integer, Integer> elementTypes,
            Map<Integer, List<Integer>> structMembers,
            Map<Integer, BigInteger> integerConstants,
            Set<Integer> constantInstructionIds, Set<Integer> nullConstantIds) {
        if (count == maskIndex) {
            if (imageInfo[3] != 0) {
                throw new IllegalArgumentException(
                        "Multisampled SPIR-V image access requires the Sample image operand");
            }
            return;
        }
        if (mask == 0) {
            throw new IllegalArgumentException(
                    "SPIR-V Image Operands mask must not be None when present");
        }
        int sample = 0x40;
        int makeAvailable = 0x100;
        int makeVisible = 0x200;
        int nonPrivate = 0x400;
        int signExtend = 0x1000;
        int zeroExtend = 0x2000;
        int volatileTexel = 0x800;
        int nontemporal = 0x4000;
        int allowed = sample | makeAvailable | makeVisible | nonPrivate
                | volatileTexel | signExtend | zeroExtend | nontemporal;
        if ((mask & (signExtend | zeroExtend)) != 0 && moduleVersion < 0x00010400) {
            throw new IllegalArgumentException(
                    "SPIR-V SignExtend and ZeroExtend require SPIR-V 1.4 or later");
        }
        int vulkanMemoryOperands = makeAvailable | makeVisible | nonPrivate | volatileTexel;
        if ((mask & vulkanMemoryOperands) != 0) {
            if (moduleVersion < 0x00010500) {
                throw new IllegalArgumentException(
                        "SPIR-V Vulkan image memory operands require SPIR-V 1.5 or later");
            }
            if (memoryModel != 3) {
                throw new IllegalArgumentException(
                        "SPIR-V Vulkan image memory operands require the Vulkan memory model (found "
                                + memoryModel + ")");
            }
            if (!capabilities.contains(5345)) {
                throw new IllegalArgumentException(
                        "SPIR-V Vulkan image memory operands require VulkanMemoryModel capability");
            }
        }
        if ((mask & nontemporal) != 0 && moduleVersion < 0x00010600) {
            throw new IllegalArgumentException(
                    "SPIR-V Nontemporal requires SPIR-V 1.6 or later");
        }
        if ((mask & ~allowed) != 0) {
            throw new IllegalArgumentException(
                    "SPIR-V OpImageRead/Write uses an Image Operand not valid for texel access");
        }
        boolean writing = opcode == 99;
        if ((mask & makeAvailable) != 0 && !writing) {
            throw new IllegalArgumentException(
                    "MakeTexelAvailable is only valid with OpImageWrite");
        }
        if ((mask & makeVisible) != 0 && opcode != 98 && opcode != 320) {
            throw new IllegalArgumentException(
                    "MakeTexelVisible is only valid with OpImageRead or OpImageSparseRead");
        }
        if ((mask & (makeAvailable | makeVisible)) != 0
                && (mask & nonPrivate) == 0) {
            throw new IllegalArgumentException(
                    "MakeTexelAvailable/Visible requires NonPrivateTexel");
        }
        if ((mask & signExtend) != 0 && (mask & zeroExtend) != 0) {
            throw new IllegalArgumentException(
                    "SPIR-V SignExtend and ZeroExtend image operands are mutually exclusive");
        }
        if (writing && (mask & (signExtend | zeroExtend)) != 0) {
            throw new IllegalArgumentException(
                    "SPIR-V SignExtend/ZeroExtend image operands are not valid with OpImageWrite");
        }
        if (((mask & sample) != 0) != (imageInfo[3] == 1)) {
            throw new IllegalArgumentException(
                    "SPIR-V Sample image operand must be present if and only if the image is multisampled");
        }
        for (int operandBit : new int[] {sample, makeAvailable, makeVisible}) {
            if ((mask & operandBit) == 0) continue;
            int operandId = imageOperandId(code, start, cursor, maskIndex, mask, operandBit);
            Integer operandType = resultTypes.get(operandId);
            if (operandType == null || !Integer.valueOf(21).equals(typeOpcodes.get(operandType))
                    || !Integer.valueOf(32).equals(integerWidths.get(operandType))) {
                String operandName = operandBit == sample ? "Sample" : "Scope";
                throw new IllegalArgumentException(
                        "SPIR-V " + operandName + " image operand must be a 32-bit integer scalar");
            }
            if (operandBit == makeAvailable || operandBit == makeVisible) {
                boolean shaderCapability = hasCapability(capabilities, 1);
                boolean cooperativeMatrixNv = capabilities.contains(5357);
                if (shaderCapability && cooperativeMatrixNv
                        && !constantInstructionIds.contains(operandId)) {
                    throw new IllegalArgumentException(
                            "SPIR-V Scope image operand must be a constant with CooperativeMatrixNV");
                }
                if (shaderCapability && !cooperativeMatrixNv
                        && !integerConstants.containsKey(operandId)
                        && !nullConstantIds.contains(operandId)) {
                    throw new IllegalArgumentException(
                            "SPIR-V Scope image operand must be an OpConstant with Shader capability");
                }
                BigInteger scope = integerConstants.get(operandId);
                if (scope != null && (scope.signum() < 0
                        || scope.compareTo(BigInteger.valueOf(6)) > 0)) {
                    throw new IllegalArgumentException(
                            "SPIR-V Scope image operand constant must be in the range 0 through 6");
                }
                if (BigInteger.valueOf(6).equals(scope) && !hasCapability(capabilities, 4479)) {
                    throw new IllegalArgumentException(
                            "SPIR-V ShaderCallKHR Scope requires RayTracingKHR capability");
                }
            }
        }
        if ((mask & (signExtend | zeroExtend)) != 0) {
            int valueType;
            if (writing) {
                valueType = resultTypes.getOrDefault(word(code, start, cursor + 3), 0);
            } else if (opcode == 320) {
                List<Integer> sparseResultMembers = structMembers.get(
                        word(code, start, cursor + 1));
                valueType = sparseResultMembers != null && sparseResultMembers.size() == 2
                        ? sparseResultMembers.get(1) : 0;
            } else {
                valueType = word(code, start, cursor + 1);
            }
            Integer component = numericComponentType(valueType, typeOpcodes, elementTypes);
            if (component == null || !Integer.valueOf(21).equals(typeOpcodes.get(component))) {
                throw new IllegalArgumentException(
                        "SPIR-V SignExtend/ZeroExtend requires an integer texel type");
            }
            if ((mask & zeroExtend) != 0
                    && !Integer.valueOf(0).equals(integerSignedness.get(component))) {
                throw new IllegalArgumentException(
                        "SPIR-V ZeroExtend requires an unsigned integer texel type");
            }
        }
    }

    private static int imageOperandId(ByteBuffer code, int start, int cursor,
            int maskIndex, int mask, int requestedBit) {
        String[] parameters = SpirvOperandGrammarData.parameters("ImageOperands", mask);
        if (parameters == null) {
            throw new IllegalArgumentException("Unknown SPIR-V Image Operands mask");
        }
        int wordIndex = maskIndex + 1;
        for (int bit = 0; bit < 31; bit++) {
            int flag = 1 << bit;
            if ((mask & flag) == 0) continue;
            String[] operands = SpirvOperandGrammarData.parameters("ImageOperands", flag);
            if (flag == requestedBit) return word(code, start, cursor + wordIndex);
            if (operands != null) wordIndex += operands.length;
        }
        throw new IllegalArgumentException("Missing SPIR-V image operand " + requestedBit);
    }

    private static Integer numericComponentType(int typeId,
            Map<Integer, Integer> typeOpcodes, Map<Integer, Integer> elementTypes) {
        Integer opcode = typeOpcodes.get(typeId);
        if (Integer.valueOf(21).equals(opcode) || Integer.valueOf(22).equals(opcode)) {
            return typeId;
        }
        if (Integer.valueOf(23).equals(opcode)) {
            Integer componentType = elementTypes.get(typeId);
            Integer componentOpcode = componentType == null ? null : typeOpcodes.get(componentType);
            return Integer.valueOf(21).equals(componentOpcode)
                    || Integer.valueOf(22).equals(componentOpcode) ? componentType : null;
        }
        return null;
    }

    private static boolean isFloat32(int typeId, Map<Integer, Integer> typeOpcodes,
            Map<Integer, Integer> floatWidths) {
        return Integer.valueOf(22).equals(typeOpcodes.get(typeId))
                && Integer.valueOf(32).equals(floatWidths.get(typeId));
    }

    private static boolean currentTypeEquals(int resolvedType, Integer resultPointerType,
            Map<Integer, Integer> pointerPointeeTypes) {
        return resultPointerType != null
                && Integer.valueOf(resolvedType).equals(pointerPointeeTypes.get(resultPointerType));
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
            case 86 -> {
                reference(code, start, cursor, count, 3, opcode, references, bound);
                reference(code, start, cursor, count, 4, opcode, references, bound);
            }
            case 96, 97 -> {
                reference(code, start, cursor, count, 3, opcode, references, bound);
                reference(code, start, cursor, count, 4, opcode, references, bound);
                reference(code, start, cursor, count, 5, opcode, references, bound);
                collectImageOperandReferences(code, start, cursor, count, 6,
                        opcode, references, bound);
            }
            case 95 -> {
                reference(code, start, cursor, count, 3, opcode, references, bound);
                reference(code, start, cursor, count, 4, opcode, references, bound);
                collectImageOperandReferences(code, start, cursor, count, 5,
                        opcode, references, bound);
            }
            case 98 -> {
                reference(code, start, cursor, count, 3, opcode, references, bound);
                reference(code, start, cursor, count, 4, opcode, references, bound);
                collectImageOperandReferences(code, start, cursor, count, 5,
                        opcode, references, bound);
            }
            case 320 -> {
                reference(code, start, cursor, count, 3, opcode, references, bound);
                reference(code, start, cursor, count, 4, opcode, references, bound);
                collectImageOperandReferences(code, start, cursor, count, 5,
                        opcode, references, bound);
            }
            case 99 -> {
                reference(code, start, cursor, count, 1, opcode, references, bound);
                reference(code, start, cursor, count, 2, opcode, references, bound);
                reference(code, start, cursor, count, 3, opcode, references, bound);
                collectImageOperandReferences(code, start, cursor, count, 4,
                        opcode, references, bound);
            }
            case 100 -> reference(code, start, cursor, count, 3, opcode, references, bound);
            case 1, 41, 42, 43, 44, 45, 46, 48, 49, 50 ->
                reference(code, start, cursor, count, 1, opcode, references, bound);
            default -> {
                // Operand positions for this opcode are not modeled yet.
            }
        }
    }

    private static void collectImageOperandReferences(ByteBuffer code, int start,
            int cursor, int count, int maskIndex, int opcode,
            List<Integer> references, int bound) {
        if (count == maskIndex) return;
        requireOperands(count, maskIndex + 1, opcode);
        int mask = word(code, start, cursor + maskIndex);
        String[] parameters = SpirvOperandGrammarData.parameters("ImageOperands", mask);
        if (parameters == null) {
            throw new IllegalArgumentException(
                    "Malformed SPIR-V image instruction: unknown Image Operands mask " + mask);
        }
        int expectedCount = maskIndex + 1;
        for (String parameter : parameters) {
            String category = SpirvOperandGrammarData.category(parameter);
            if ("Id".equals(category)) {
                requireOperands(count, expectedCount + 1, opcode);
                addId(references, word(code, start, cursor + expectedCount),
                        bound, "image operand", opcode);
            } else if (!"Literal".equals(category)) {
                throw new IllegalArgumentException(
                        "Unsupported SPIR-V Image Operands parameter kind " + parameter);
            }
            expectedCount++;
        }
        if (count != expectedCount) {
            throw new IllegalArgumentException(
                    "Malformed SPIR-V image instruction Image Operands count");
        }
    }

    private static void validateImageConstantOperands(ByteBuffer code, int start,
            int words, Set<Integer> constantInstructionIds) {
        for (int cursor = 5; cursor < words;) {
            int header = word(code, start, cursor);
            int count = header >>> 16;
            int opcode = header & 0xffff;
            int maskIndex = switch (opcode) {
                case 87, 88, 91, 92 -> 5;
                case 89, 90, 93, 94, 96, 97 -> 6;
                case 95, 98, 320 -> 5;
                case 99 -> 4;
                default -> -1;
            };
            if (maskIndex >= 0 && count > maskIndex) {
                int mask = word(code, start, cursor + maskIndex);
                for (int constantBit : new int[] {0x8, 0x20}) {
                    if ((mask & constantBit) == 0) continue;
                    int operandId = imageOperandId(code, start, cursor,
                            maskIndex, mask, constantBit);
                    if (!constantInstructionIds.contains(operandId)) {
                        throw new IllegalArgumentException(
                                "SPIR-V ConstOffset and ConstOffsets operands must reference constant instructions");
                    }
                }
            }
            cursor += count;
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

    private static BigInteger unsignedWord(int value) {
        return BigInteger.valueOf(Integer.toUnsignedLong(value));
    }

    private static int word(ByteBuffer code, int start, int index) {
        return code.getInt(start + index * Integer.BYTES);
    }
}
