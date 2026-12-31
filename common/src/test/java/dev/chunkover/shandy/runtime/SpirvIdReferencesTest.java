package dev.chunkover.shandy.runtime;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SpirvIdReferencesTest {
    private static ByteBuffer module(int bound, int... instructions) {
        return moduleWithVersion(0x00010600, bound, instructions);
    }

    private static ByteBuffer moduleWithVersion(int version, int bound, int... instructions) {
        boolean cooperativeMatrix = containsCooperativeMatrixInstruction(instructions);
        int[] body = cooperativeMatrix
                ? prepend(cooperativeMatrixExtension(), instructions) : instructions;
        return rawModuleWithVersion(version, bound, body);
    }

    private static ByteBuffer rawModuleWithVersion(int version, int bound, int... instructions) {
        ByteBuffer code = ByteBuffer.allocateDirect((5 + instructions.length) * Integer.BYTES)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(version).putInt(0).putInt(bound).putInt(0);
        for (int word : instructions) code.putInt(word);
        return code.flip();
    }

    private static boolean containsCooperativeMatrixInstruction(int[] instructions) {
        for (int cursor = 0; cursor < instructions.length;) {
            int header = instructions[cursor];
            int count = header >>> 16;
            int opcode = header & 0xffff;
            if (opcode >= 4456 && opcode <= 4460) return true;
            if (count <= 0 || count > instructions.length - cursor) return false;
            cursor += count;
        }
        return false;
    }

    private static int[] cooperativeMatrixExtension() {
        return new int[] {
                instruction(8, 10),
                0x5f565053, 0x5f52484b, 0x706f6f63, 0x74617265,
                0x5f657669, 0x7274616d, 0x00007869
        };
    }

    private static int[] prepend(int[] prefix, int[] values) {
        int[] result = new int[prefix.length + values.length];
        System.arraycopy(prefix, 0, result, 0, prefix.length);
        System.arraycopy(values, 0, result, prefix.length, values.length);
        return result;
    }

    private static int instruction(int count, int opcode) {
        return (count << 16) | opcode;
    }

    @Test
    void rejectsMemoryModelWithoutRequiredShaderCapability() {
        ByteBuffer code = module(1,
                instruction(3, 14), 0, 1); // Logical, GLSL450 requires Shader

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsMemoryModelWithRequiredShaderCapability() {
        ByteBuffer code = module(1,
                instruction(2, 17), 1, // OpCapability Shader
                instruction(3, 14), 0, 1); // Logical, GLSL450

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsLoopControlWithoutRequiredCapability() {
        ByteBuffer code = module(3,
                instruction(5, 246), 1, 2, 65536, 1,
                instruction(2, 248), 1,
                instruction(2, 248), 2);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsLoopControlWithRequiredCapability() {
        ByteBuffer code = module(3,
                instruction(2, 17), 5888,
                instruction(5, 246), 1, 2, 65536, 1,
                instruction(2, 248), 1,
                instruction(2, 248), 2);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsLoadMemoryAccessWithoutRequiredCapability() {
        ByteBuffer code = module(4,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 32), 2, 7, 1,
                instruction(5, 61), 1, 3, 2, 8);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void validatesMemoryAccessAliasingIdReferences() {
        ByteBuffer valid = module(5,
                instruction(2, 17), 5910,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 2, 1,
                instruction(4, 32), 3, 7, 1,
                instruction(4, 59), 3, 4, 7,
                instruction(5, 62), 4, 2, 65536, 2);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(valid));

        ByteBuffer outOfBound = module(5,
                instruction(2, 17), 5910,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 2, 1,
                instruction(4, 32), 3, 7, 1,
                instruction(4, 59), 3, 4, 7,
                instruction(5, 62), 4, 2, 65536, 9);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(outOfBound));
    }

    @Test
    void validatesMemoryAccessNoAliasIdReferences() {
        ByteBuffer valid = module(5,
                instruction(2, 17), 5910,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 2, 1,
                instruction(4, 32), 3, 7, 1,
                instruction(4, 59), 3, 4, 7,
                instruction(5, 62), 4, 2, 131072, 2);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(valid));

        ByteBuffer undefined = module(6,
                instruction(2, 17), 5910,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 2, 1,
                instruction(4, 32), 3, 7, 1,
                instruction(4, 59), 3, 4, 7,
                instruction(5, 62), 4, 2, 131072, 5);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(undefined));
    }

    @Test
    void validatesSecondCopyMemoryAccessMaskAfterFirstMaskParameters() {
        ByteBuffer valid = module(6,
                instruction(2, 17), 5910,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 2, 1,
                instruction(4, 32), 3, 7, 1,
                instruction(4, 59), 3, 4, 7,
                instruction(4, 59), 3, 5, 7,
                instruction(7, 63), 4, 5, 2, 4, 131072, 2);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(valid));

        ByteBuffer undefinedAliasScope = module(6,
                instruction(2, 17), 5910,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 2, 1,
                instruction(4, 32), 3, 7, 1,
                instruction(4, 59), 3, 4, 7,
                instruction(4, 59), 3, 5, 7,
                instruction(7, 63), 4, 5, 2, 4, 131072, 6);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(undefinedAliasScope));
    }

    @Test
    void validatesSecondCopyMemorySizedAccessMaskAfterFirstMaskParameters() {
        ByteBuffer valid = module(6,
                instruction(2, 17), 5910,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 2, 1,
                instruction(4, 32), 3, 7, 1,
                instruction(4, 59), 3, 4, 7,
                instruction(4, 59), 3, 5, 7,
                instruction(8, 64), 4, 5, 2, 131072, 2, 131072, 2);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(valid));

        ByteBuffer undefinedSecondMaskParameter = module(6,
                instruction(2, 17), 5910,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 2, 1,
                instruction(4, 32), 3, 7, 1,
                instruction(4, 59), 3, 4, 7,
                instruction(4, 59), 3, 5, 7,
                instruction(8, 64), 4, 5, 2, 131072, 2, 131072, 6);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(undefinedSecondMaskParameter));
    }

    @Test
    void validatesSecondUntypedGroupAsyncCopyMaskAfterFirstMaskParameters() {
        ByteBuffer valid = module(5,
                instruction(2, 17), 5910,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 2, 1,
                instruction(14, 4434), 1, 3,
                2, 2, 2, 2, 2, 2, 2,
                131072, 2, 131072, 2);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(valid));

        ByteBuffer undefinedSecondMaskParameter = module(5,
                instruction(2, 17), 5910,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 2, 1,
                instruction(14, 4434), 1, 3,
                2, 2, 2, 2, 2, 2, 2,
                131072, 2, 131072, 4);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(undefinedSecondMaskParameter));
    }

    @Test
    void validatesMemoryAccessAlignmentLiteral() {
        ByteBuffer valid = module(5,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(6, 61), 1, 4, 3, 2, 4);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(valid));

        ByteBuffer nonPowerOfTwo = module(5,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(6, 61), 1, 4, 3, 2, 3);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(nonPowerOfTwo));

        ByteBuffer zero = module(5,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(6, 61), 1, 4, 3, 2, 0);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(zero));
    }

    @Test
    void rejectsUnknownMemoryAccessMask() {
        ByteBuffer code = module(4,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 32), 2, 7, 1,
                instruction(5, 61), 1, 3, 2, 0x40000000);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsLoadMemoryAccessWithRequiredCapability() {
        ByteBuffer code = module(6,
                instruction(8, 10), 1599492179, 1599227979, 1802270070, 1834970721,
                1919905125, 1869438841, 7103844,
                instruction(2, 17), 5345,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 43), 1, 4, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(6, 61), 1, 5, 3, 8, 4);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void validatesGeneratedStoreMemoryAccessOperandPosition() {
        ByteBuffer valid = module(5,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(4, 43), 1, 4, 1,
                instruction(4, 62), 3, 4, 1);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(valid));

        ByteBuffer unknownMask = module(5,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(4, 43), 1, 4, 1,
                instruction(4, 62), 3, 4, 0x40000000);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(unknownMask));
    }

    @Test
    void validatesBothUntypedGroupAsyncCopyMemoryAccessMasks() {
        ByteBuffer code = module(4,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 2, 1,
                instruction(13, 4434), 1, 3,
                2, 2, 2, 2, 2, 2, 2,
                0, 16, 2);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void validatesCooperativeMatrixKhrMemoryAccessStrideOrder() {
        ByteBuffer loadWithoutOptionalOperands = module(10,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(4, 43), 1, 8, 1,
                instruction(2, 17), 6022,
                instruction(7, 4456), 5, 1, 8, 8, 8, 8,
                instruction(5, 4457), 5, 4, 3, 8);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(loadWithoutOptionalOperands));

        ByteBuffer loadWithStrideOnly = module(10,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(4, 43), 1, 8, 1,
                instruction(2, 17), 6022,
                instruction(7, 4456), 5, 1, 8, 8, 8, 8,
                instruction(6, 4457), 5, 4, 3, 8, 8);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(loadWithStrideOnly));

        ByteBuffer storeWithoutOptionalOperands = module(10,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(4, 43), 1, 8, 1,
                instruction(2, 17), 6022,
                instruction(7, 4456), 5, 1, 8, 8, 8, 8,
                instruction(3, 45), 5, 9,
                instruction(4, 4458), 3, 9, 8);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(storeWithoutOptionalOperands));

        ByteBuffer storeWithStrideOnly = module(10,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(4, 43), 1, 8, 1,
                instruction(2, 17), 6022,
                instruction(7, 4456), 5, 1, 8, 8, 8, 8,
                instruction(3, 45), 5, 9,
                instruction(5, 4458), 3, 9, 8, 8);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(storeWithStrideOnly));

        // The optional operand in this position is Stride, not MemoryAccess.
        ByteBuffer nonIntegerStride = module(10,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(4, 43), 1, 8, 1,
                instruction(2, 17), 6022,
                instruction(7, 4456), 5, 1, 8, 8, 8, 8,
                instruction(6, 4457), 5, 4, 3, 8, 3);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(nonIntegerStride));
    }

    @Test
    void rejectsNon32BitCooperativeMatrixLayoutAndStrideTypes() {
        ByteBuffer non32BitLayout = module(11,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 21), 9, 64, 0,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(4, 43), 1, 8, 1,
                instruction(2, 17), 6022,
                instruction(7, 4456), 5, 1, 8, 8, 8, 8,
                instruction(5, 43), 9, 10, 1, 0,
                instruction(6, 4457), 5, 4, 3, 10, 8);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(non32BitLayout));

        ByteBuffer non32BitStride = module(11,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 21), 9, 64, 0,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(4, 43), 1, 8, 1,
                instruction(2, 17), 6022,
                instruction(7, 4456), 5, 1, 8, 8, 8, 8,
                instruction(5, 43), 9, 10, 8, 0,
                instruction(6, 4457), 5, 4, 3, 8, 10);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(non32BitStride));
    }

    @Test
    void rejectsInvalidCooperativeMatrixMemoryLayouts() {
        ByteBuffer nonConstantLayout = module(10,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(4, 43), 1, 8, 1,
                instruction(2, 17), 6022,
                instruction(7, 4456), 5, 1, 8, 8, 8, 8,
                instruction(6, 4457), 5, 4, 3, 3, 8);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(nonConstantLayout));

        ByteBuffer unknownLayout = module(10,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(4, 43), 1, 8, 2,
                instruction(2, 17), 6022,
                instruction(7, 4456), 5, 1, 8, 8, 8, 8,
                instruction(6, 4457), 5, 4, 3, 8, 8);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(unknownLayout));
    }

    @Test
    void validatesParameterizedCooperativeMatrixMemoryAccessAfterStride() {
        ByteBuffer validAlignedLoad = module(10,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(4, 43), 1, 8, 1,
                instruction(2, 17), 6022,
                instruction(7, 4456), 5, 1, 8, 8, 8, 8,
                instruction(8, 4457), 5, 4, 3, 8, 8, 2, 4);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(validAlignedLoad));

        ByteBuffer zeroAlignmentLoad = module(10,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(4, 43), 1, 8, 1,
                instruction(2, 17), 6022,
                instruction(7, 4456), 5, 1, 8, 8, 8, 8,
                instruction(8, 4457), 5, 4, 3, 8, 8, 2, 0);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(zeroAlignmentLoad));

        ByteBuffer trailingOperand = module(10,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(4, 43), 1, 8, 1,
                instruction(2, 17), 6022,
                instruction(7, 4456), 5, 1, 8, 8, 8, 8,
                instruction(9, 4457), 5, 4, 3, 8, 8, 2, 4, 1);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(trailingOperand));
    }

    @Test
    void validatesCooperativeMatrixLengthAndMulAdd() {
        int[] declarations = {
                instruction(2, 17), 6022,
                instruction(4, 21), 1, 32, 1,
                instruction(4, 21), 2, 32, 0,
                instruction(4, 43), 1, 8, 3,
                instruction(4, 43), 1, 9, 16,
                instruction(4, 43), 1, 10, 16,
                instruction(4, 43), 1, 11, 16,
                instruction(4, 43), 1, 12, 0,
                instruction(4, 43), 1, 13, 1,
                instruction(4, 43), 1, 14, 2,
                instruction(7, 4456), 20, 1, 8, 9, 10, 12,
                instruction(7, 4456), 21, 1, 8, 10, 11, 13,
                instruction(7, 4456), 22, 1, 8, 9, 11, 14,
                instruction(7, 4456), 23, 1, 8, 9, 11, 14
        };
        int[] valid = prepend(declarations, new int[] {
                instruction(3, 1), 20, 24,
                instruction(3, 1), 21, 25,
                instruction(3, 1), 22, 26,
                instruction(4, 4460), 2, 27, 20,
                instruction(6, 4459), 23, 28, 24, 25, 26
        });
        assertDoesNotThrow(() -> SpirvIdReferences.validate(module(40, valid)));

        int[] invalidLength = prepend(declarations, new int[] {
                instruction(4, 4460), 1, 27, 20
        });
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(module(40, invalidLength)));

        int[] invalidMulAdd = prepend(declarations, new int[] {
                instruction(3, 1), 20, 24,
                instruction(3, 1), 21, 25,
                instruction(3, 1), 22, 26,
                instruction(6, 4459), 20, 28, 24, 25, 26
        });
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(module(40, invalidMulAdd)));
    }

    @Test
    void validatesCooperativeMatrixArithmeticAndConversions() {
        int[] declarations = {
                instruction(2, 17), 6022,
                instruction(4, 21), 1, 32, 1,
                instruction(4, 21), 2, 32, 0,
                instruction(4, 43), 1, 8, 3,
                instruction(4, 43), 1, 9, 8,
                instruction(4, 43), 1, 10, 8,
                instruction(4, 43), 1, 11, 2,
                instruction(7, 4456), 20, 1, 8, 9, 10, 11,
                instruction(7, 4456), 21, 2, 8, 9, 10, 11
        };
        int[] valid = prepend(declarations, new int[] {
                instruction(3, 1), 20, 24,
                instruction(3, 1), 20, 25,
                instruction(3, 1), 1, 26,
                instruction(5, 128), 20, 30, 24, 25,
                instruction(4, 126), 20, 31, 24,
                instruction(5, 143), 20, 32, 24, 26,
                instruction(4, 113), 21, 33, 24
        });
        assertDoesNotThrow(() -> SpirvIdReferences.validate(module(40, valid)));

        int[] mismatchedArithmetic = prepend(declarations, new int[] {
                instruction(3, 1), 20, 24,
                instruction(3, 1), 21, 25,
                instruction(5, 128), 20, 30, 24, 25
        });
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(module(40, mismatchedArithmetic)));

        int[] mismatchedConversion = prepend(declarations, new int[] {
                instruction(3, 1), 20, 24,
                instruction(4, 113), 21, 33, 24
        });
        // The conversion preserves dimensions, scope, and use; only component
        // signedness differs, so this is valid for OpUConvert.
        assertDoesNotThrow(() -> SpirvIdReferences.validate(module(40, mismatchedConversion)));
    }

    @Test
    void validatesCooperativeMatrixSelectCondition() {
        int[] declarations = {
                instruction(2, 17), 6022,
                instruction(2, 20), 3,
                instruction(4, 21), 1, 32, 1,
                instruction(4, 43), 1, 8, 3,
                instruction(4, 43), 1, 9, 8,
                instruction(4, 43), 1, 10, 8,
                instruction(4, 43), 1, 11, 2,
                instruction(7, 4456), 20, 1, 8, 9, 10, 11,
                instruction(3, 1), 3, 22,
                instruction(3, 1), 20, 23
        };
        int[] valid = prepend(declarations, new int[] {
                instruction(6, 169), 20, 30, 22, 23, 23
        });
        assertDoesNotThrow(() -> SpirvIdReferences.validate(module(40, valid)));

        int[] vectorCondition = prepend(declarations, new int[] {
                instruction(4, 23), 4, 3, 2,
                instruction(3, 1), 4, 24,
                instruction(6, 169), 20, 30, 24, 23, 23
        });
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(module(40, vectorCondition)));
    }

    @Test
    void validatesCooperativeMatrixPhiIncomingTypes() {
        int[] declarations = {
                instruction(2, 17), 6022,
                instruction(4, 21), 1, 32, 1,
                instruction(4, 43), 1, 8, 3,
                instruction(4, 43), 1, 9, 8,
                instruction(4, 43), 1, 10, 8,
                instruction(4, 43), 1, 11, 2,
                instruction(7, 4456), 20, 1, 8, 9, 10, 11,
                instruction(3, 45), 20, 23,
                instruction(3, 45), 1, 24,
                instruction(2, 248), 31
        };
        int[] valid = prepend(declarations, new int[] {
                instruction(5, 245), 20, 30, 23, 31
        });
        assertDoesNotThrow(() -> SpirvIdReferences.validate(module(40, valid)));

        int[] mismatchedIncoming = prepend(declarations, new int[] {
                instruction(5, 245), 20, 30, 24, 31
        });
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(module(40, mismatchedIncoming)));
    }

    @Test
    void validatesCooperativeMatrixCompositeConstruction() {
        ByteBuffer valid = module(32,
                instruction(2, 17), 6022,
                instruction(4, 21), 1, 32, 1,
                instruction(4, 21), 2, 32, 0,
                instruction(4, 43), 1, 8, 3,
                instruction(4, 43), 1, 9, 16,
                instruction(4, 43), 1, 10, 0,
                instruction(4, 43), 2, 11, 1,
                instruction(7, 4456), 20, 1, 8, 9, 9, 10,
                instruction(4, 44), 20, 21, 10);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(valid));

        ByteBuffer multipleConstituents = module(32,
                instruction(2, 17), 6022,
                instruction(4, 21), 1, 32, 1,
                instruction(4, 43), 1, 8, 3,
                instruction(4, 43), 1, 9, 16,
                instruction(4, 43), 1, 10, 0,
                instruction(7, 4456), 20, 1, 8, 9, 9, 10,
                instruction(5, 44), 20, 21, 10, 10);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(multipleConstituents));

        ByteBuffer mismatchedComponent = module(32,
                instruction(2, 17), 6022,
                instruction(4, 21), 1, 32, 1,
                instruction(4, 21), 2, 32, 0,
                instruction(4, 43), 1, 8, 3,
                instruction(4, 43), 1, 9, 16,
                instruction(4, 43), 2, 10, 1,
                instruction(7, 4456), 20, 1, 8, 9, 9, 8,
                instruction(4, 44), 20, 21, 10);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(mismatchedComponent));
    }

    @Test
    void validatesCooperativeMatrixStrideValueConstraints() {
        ByteBuffer zeroStrideLoad = module(14,
                instruction(4, 21), 1, 32, 1,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(4, 43), 1, 8, 3,
                instruction(4, 43), 1, 9, 8,
                instruction(4, 43), 1, 10, 8,
                instruction(4, 43), 1, 11, 0,
                instruction(4, 43), 1, 12, 0,
                instruction(4, 43), 1, 13, 1,
                instruction(2, 17), 6022,
                instruction(7, 4456), 5, 1, 8, 9, 10, 11,
                instruction(6, 4457), 5, 4, 3, 13, 12);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(zeroStrideLoad));

        ByteBuffer negativeStrideLoad = module(13,
                instruction(4, 21), 1, 32, 1,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(4, 43), 1, 8, 3,
                instruction(4, 43), 1, 9, 8,
                instruction(4, 43), 1, 10, 8,
                instruction(4, 43), 1, 11, 0,
                instruction(4, 43), 1, 12, 0xffffffff,
                instruction(2, 17), 6022,
                instruction(7, 4456), 5, 1, 8, 9, 10, 11,
                instruction(6, 4457), 5, 4, 3, 8, 12);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(negativeStrideLoad));

        ByteBuffer zeroStrideStore = module(13,
                instruction(4, 21), 1, 32, 1,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(4, 43), 1, 8, 3,
                instruction(4, 43), 1, 9, 8,
                instruction(4, 43), 1, 10, 8,
                instruction(4, 43), 1, 11, 0,
                instruction(4, 43), 1, 12, 0,
                instruction(2, 17), 6022,
                instruction(7, 4456), 5, 1, 8, 9, 10, 11,
                instruction(3, 45), 5, 10,
                instruction(5, 4458), 3, 10, 8, 12);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(zeroStrideStore));
    }

    @Test
    void validatesCooperativeMatrixUseEnumerants() {
        ByteBuffer validUse = module(10,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 8, 1,
                instruction(4, 43), 1, 9, 2,
                instruction(2, 17), 6022,
                instruction(7, 4456), 5, 1, 8, 8, 8, 9);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(validUse));

        ByteBuffer invalidUse = module(10,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 8, 1,
                instruction(4, 43), 1, 9, 3,
                instruction(2, 17), 6022,
                instruction(7, 4456), 5, 1, 8, 8, 8, 9);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(invalidUse));
    }

    @Test
    void validatesCooperativeMatrixScopeAndCapability() {
        ByteBuffer validScope = module(10,
                instruction(2, 17), 6022,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 8, 3,
                instruction(4, 43), 1, 9, 2,
                instruction(7, 4456), 5, 1, 8, 9, 9, 9);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(validScope));

        ByteBuffer missingScopeConstant = module(10,
                instruction(2, 17), 6022,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 9, 2,
                instruction(7, 4456), 5, 1, 8, 9, 9, 9);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(missingScopeConstant));

        ByteBuffer missingCapability = module(10,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 8, 3,
                instruction(4, 43), 1, 9, 2,
                instruction(7, 4456), 5, 1, 8, 9, 9, 9);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(missingCapability));
    }

    @Test
    void restrictsCooperativeMatrixVariableStorageClasses() {
        ByteBuffer workgroupStorage = module(10,
                instruction(2, 17), 6022,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 8, 3,
                instruction(4, 43), 1, 9, 2,
                instruction(7, 4456), 5, 1, 8, 9, 9, 9,
                instruction(4, 32), 6, 4, 5,
                instruction(4, 59), 6, 7, 4);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(workgroupStorage));

        ByteBuffer privateStorage = module(10,
                instruction(2, 17), 6022,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 8, 3,
                instruction(4, 43), 1, 9, 2,
                instruction(7, 4456), 5, 1, 8, 9, 9, 9,
                instruction(4, 32), 6, 6, 5,
                instruction(4, 59), 6, 7, 6);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(privateStorage));
    }

    @Test
    void requiresCooperativeMatrixExtensionDeclaration() {
        ByteBuffer missingExtension = rawModuleWithVersion(0x00010600, 10,
                instruction(2, 17), 6022,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 8, 3,
                instruction(4, 43), 1, 9, 2,
                instruction(7, 4456), 5, 1, 8, 9, 9, 9);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(missingExtension));
    }

    @Test
    void requiresVulkanMemoryModelForShaderCooperativeMatrix() {
        ByteBuffer missingVulkanMemoryModel = module(10,
                instruction(2, 17), 1,
                instruction(2, 17), 6022,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 8, 3,
                instruction(4, 43), 1, 9, 2,
                instruction(3, 14), 0, 1,
                instruction(7, 4456), 5, 1, 8, 9, 9, 9);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(missingVulkanMemoryModel));
    }

    @Test
    void rejectsNonScalarCooperativeMatrixComponentTypes() {
        ByteBuffer aggregateComponent = module(12,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 30), 9, 1,
                instruction(4, 43), 1, 8, 1,
                instruction(2, 17), 6022,
                instruction(7, 4456), 5, 9, 8, 8, 8, 8);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(aggregateComponent));
    }

    @Test
    void validatesCooperativeMatrixLoadAndStoreTypes() {
        ByteBuffer pointerToAggregate = module(12,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 30), 9, 1,
                instruction(4, 32), 2, 7, 9,
                instruction(4, 59), 2, 3, 7,
                instruction(4, 43), 1, 8, 1,
                instruction(2, 17), 6022,
                instruction(7, 4456), 5, 1, 8, 8, 8, 8,
                instruction(6, 4457), 5, 4, 3, 8, 8);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(pointerToAggregate));

        ByteBuffer nonCooperativeLoadResult = module(10,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(4, 43), 1, 8, 1,
                instruction(2, 17), 6022,
                instruction(7, 4456), 5, 1, 8, 8, 8, 8,
                instruction(6, 4457), 1, 4, 3, 8, 8);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(nonCooperativeLoadResult));

        ByteBuffer nonCooperativeStoreObject = module(10,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 32), 2, 7, 1,
                instruction(4, 59), 2, 3, 7,
                instruction(4, 43), 1, 8, 1,
                instruction(2, 17), 6022,
                instruction(7, 4456), 5, 1, 8, 8, 8, 8,
                instruction(3, 45), 1, 9,
                instruction(5, 4458), 3, 9, 8, 8);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(nonCooperativeStoreObject));
    }

    @Test
    void validatesShaderCooperativeMatrixArrayPointerProvenance() {
        int[] shaderCapabilities = {
                instruction(2, 17), 1, // Shader
                instruction(2, 17), 6022, // CooperativeMatrixKHR
                instruction(2, 17), 5345, // VulkanMemoryModel
                instruction(3, 14), 0, 3 // Logical, Vulkan
        };

        ByteBuffer directArrayElement = module(22,
                prepend(shaderCapabilities, new int[] {
                        instruction(4, 21), 1, 32, 0,
                        instruction(4, 43), 1, 12, 2, // Workgroup scope
                        instruction(4, 43), 1, 13, 8,
                        instruction(4, 43), 1, 14, 8,
                        instruction(4, 43), 1, 15, 2, // MatrixAccumulatorKHR
                        instruction(4, 43), 1, 16, 0, // RowMajor
                        instruction(4, 43), 1, 17, 8, // Stride
                        instruction(4, 43), 1, 18, 4, // Array length
                        instruction(4, 43), 1, 19, 0, // Array index
                        instruction(7, 4456), 10, 1, 12, 13, 14, 15,
                        instruction(4, 28), 5, 1, 18,
                        instruction(4, 32), 2, 12, 5,
                        instruction(4, 59), 2, 3, 12,
                        instruction(4, 32), 6, 12, 1,
                        instruction(5, 65), 6, 7, 3, 19,
                        instruction(6, 4457), 10, 11, 7, 16, 17
                }));
        assertDoesNotThrow(() -> SpirvIdReferences.validate(directArrayElement));

        ByteBuffer nestedStructArrayElement = module(24,
                prepend(shaderCapabilities, new int[] {
                        instruction(4, 21), 1, 32, 0,
                        instruction(4, 43), 1, 12, 2,
                        instruction(4, 43), 1, 13, 8,
                        instruction(4, 43), 1, 14, 8,
                        instruction(4, 43), 1, 15, 2,
                        instruction(4, 43), 1, 16, 0,
                        instruction(4, 43), 1, 17, 8,
                        instruction(4, 43), 1, 18, 4,
                        instruction(4, 43), 1, 19, 0,
                        instruction(4, 43), 1, 20, 0,
                        instruction(7, 4456), 10, 1, 12, 13, 14, 15,
                        instruction(4, 28), 5, 1, 18,
                        instruction(3, 30), 6, 5,
                        instruction(4, 32), 2, 12, 6,
                        instruction(4, 59), 2, 3, 12,
                        instruction(4, 32), 21, 12, 5,
                        instruction(5, 65), 21, 22, 3, 20,
                        instruction(4, 32), 7, 12, 1,
                        instruction(5, 65), 7, 8, 22, 19,
                        instruction(6, 4457), 10, 11, 8, 16, 17
                }));
        assertDoesNotThrow(() -> SpirvIdReferences.validate(nestedStructArrayElement));

        ByteBuffer scalarVariable = module(22,
                prepend(shaderCapabilities, new int[] {
                        instruction(4, 21), 1, 32, 0,
                        instruction(4, 43), 1, 12, 2,
                        instruction(4, 43), 1, 13, 8,
                        instruction(4, 43), 1, 14, 8,
                        instruction(4, 43), 1, 15, 2,
                        instruction(4, 43), 1, 16, 0,
                        instruction(4, 43), 1, 17, 8,
                        instruction(7, 4456), 10, 1, 12, 13, 14, 15,
                        instruction(4, 32), 2, 12, 1,
                        instruction(4, 59), 2, 3, 12,
                        instruction(6, 4457), 10, 11, 3, 16, 17
                }));
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(scalarVariable));
    }

    @Test
    void rejectsMemorySemanticsWithoutRequiredCapability() {
        ByteBuffer code = module(4,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 2, 1,
                instruction(4, 43), 1, 3, 64,
                instruction(3, 225), 2, 3);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsMemorySemanticsWithRequiredCapability() {
        ByteBuffer code = module(5,
                instruction(2, 17), 1,
                instruction(3, 14), 0, 1,
                instruction(4, 21), 2, 32, 0,
                instruction(4, 43), 2, 3, 1,
                instruction(4, 43), 2, 4, 64,
                instruction(3, 225), 3, 4);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsNonConstantMemoryScopeAndSemanticsOperands() {
        ByteBuffer nonConstantScope = module(5,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 45), 1, 2,
                instruction(4, 43), 1, 3, 64,
                instruction(3, 225), 2, 3);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(nonConstantScope));

        ByteBuffer nonConstantSemantics = module(5,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 2, 1,
                instruction(3, 45), 1, 3,
                instruction(3, 225), 2, 3);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(nonConstantSemantics));
    }

    @Test
    void acceptsSpecializationConstantsForMemoryScopeAndSemantics() {
        ByteBuffer specConstant = module(5,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 50), 1, 2, 7,
                instruction(4, 50), 1, 3, 0x40000000,
                instruction(3, 225), 2, 3);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(specConstant));

        ByteBuffer specConstantOperation = module(6,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 50), 1, 2, 1,
                instruction(4, 50), 1, 3, 64,
                instruction(6, 52), 1, 4, 128, 2, 3,
                instruction(3, 225), 2, 4);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(specConstantOperation));
    }

    @Test
    void rejectsNon32BitMemoryScopeAndSemanticsOperands() {
        ByteBuffer narrowScope = module(5,
                instruction(4, 21), 1, 16, 0,
                instruction(4, 43), 1, 2, 1,
                instruction(4, 43), 1, 3, 64,
                instruction(3, 225), 2, 3);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(narrowScope));
    }

    @Test
    void validatesScopeOperandsOutsideMemorySemanticsInstructions() {
        ByteBuffer nonConstantScope = module(5,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 45), 1, 2,
                instruction(4, 5056), 1, 3, 2);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(nonConstantScope));

        ByteBuffer unknownScope = module(5,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 2, 7,
                instruction(4, 5056), 1, 3, 2);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(unknownScope));
    }

    @Test
    void rejectsUnknownMemoryScopeAndSemanticsEnumerants() {
        ByteBuffer unknownScope = module(4,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 2, 7,
                instruction(4, 43), 1, 3, 64,
                instruction(3, 225), 2, 3);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(unknownScope));

        ByteBuffer unknownSemanticsFlag = module(4,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 2, 1,
                instruction(4, 43), 1, 3, 32,
                instruction(3, 225), 2, 3);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(unknownSemanticsFlag));
    }

    @Test
    void rejectsMemorySemanticsRequirementsAcrossExtendedInstructions() {
        ByteBuffer namedBarrier = module(5,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 2, 0,
                instruction(4, 43), 1, 3, 1,
                instruction(4, 43), 1, 4, 64,
                instruction(4, 329), 2, 3, 4);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(namedBarrier));

        ByteBuffer atomicFloat = module(6,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 2, 0,
                instruction(4, 43), 1, 3, 1,
                instruction(4, 43), 1, 4, 64,
                instruction(7, 5614), 1, 5, 2, 3, 4, 2);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(atomicFloat));

        ByteBuffer barrierArrive = module(5,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 2, 0,
                instruction(4, 43), 1, 3, 1,
                instruction(4, 43), 1, 4, 64,
                instruction(4, 6142), 3, 3, 4);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(barrierArrive));

        ByteBuffer barrierWait = module(5,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 2, 0,
                instruction(4, 43), 1, 3, 1,
                instruction(4, 43), 1, 4, 64,
                instruction(4, 6143), 3, 3, 4);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(barrierWait));
    }

    @Test
    void acceptsForwardReferencedStructMemberType() {
        ByteBuffer code = module(5,
                instruction(3, 30), 2, 3, // OpTypeStruct %2 %3 (forward reference)
                instruction(3, 22), 3, 32); // OpTypeFloat %3

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsUndefinedVectorComponentType() {
        ByteBuffer code = module(5,
                instruction(4, 23), 2, 4, 4); // OpTypeVector %2 %4 4; %4 is undefined

        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsTypedInstructionUsingValueIdAsResultType() {
        ByteBuffer code = module(7,
                instruction(2, 17), 1,
                instruction(2, 19), 1, // OpTypeVoid %1
                instruction(3, 33), 2, 1, // OpTypeFunction %2 %1
                instruction(4, 21), 3, 32, 0, // OpTypeInt %3 32 0
                instruction(4, 43), 3, 4, 1, // OpConstant %3 %4 1
                instruction(5, 54), 4, 5, 0, 2); // OpFunction result type incorrectly uses value %4

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsLoadAndStoreWithMatchingPointerPointeeTypes() {
        ByteBuffer code = module(6,
                instruction(4, 21), 1, 32, 0, // OpTypeInt %1 32 0
                instruction(4, 32), 2, 0, 1, // OpTypePointer %2 UniformConstant %1
                instruction(4, 59), 2, 3, 0, // OpVariable %2 %3 UniformConstant
                instruction(4, 43), 1, 4, 1, // OpConstant %1 %4 1
                instruction(4, 61), 1, 5, 3, // OpLoad %1 %5 %3
                instruction(3, 62), 3, 4); // OpStore %3 %4

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsLoadResultTypeThatDiffersFromPointerPointee() {
        ByteBuffer code = module(7,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(4, 32), 3, 0, 1,
                instruction(4, 59), 3, 4, 0,
                instruction(4, 61), 2, 5, 4);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsStoreObjectTypeThatDiffersFromPointerPointee() {
        ByteBuffer code = module(7,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(4, 32), 3, 0, 1,
                instruction(4, 59), 3, 4, 0,
                instruction(4, 43), 2, 5, 0x3f800000,
                instruction(3, 62), 4, 5);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsLoadUsingNonPointerOperand() {
        ByteBuffer code = module(5,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 2, 1,
                instruction(4, 61), 1, 3, 2);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsAccessChainWithMatchingPointerStorageClasses() {
        ByteBuffer code = module(8,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 30), 4, 1,
                instruction(4, 32), 2, 0, 4,
                instruction(4, 32), 5, 0, 1,
                instruction(4, 59), 2, 3, 0,
                instruction(4, 43), 1, 7, 0,
                instruction(5, 65), 5, 6, 3, 7);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void accepts64BitIntegerConstantAsStructAccessIndex() {
        ByteBuffer code = module(9,
                instruction(4, 21), 1, 64, 0, // OpTypeInt %1 64 0
                instruction(3, 22), 2, 32, // OpTypeFloat %2
                instruction(3, 30), 3, 2, // OpTypeStruct %3 %2
                instruction(4, 32), 4, 0, 3, // OpTypePointer %4 Uniform %3
                instruction(4, 32), 5, 0, 2, // OpTypePointer %5 Uniform %2
                instruction(4, 59), 4, 6, 0, // OpVariable %4 %6 Uniform
                instruction(5, 43), 1, 7, 0, 0, // OpConstant %1 %7 0 (64-bit)
                instruction(5, 65), 5, 8, 6, 7); // OpAccessChain %5 %8 %6 %7

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsAccessChainWithMismatchedPointerStorageClasses() {
        ByteBuffer code = module(8,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 30), 4, 1,
                instruction(4, 32), 2, 0, 4,
                instruction(4, 32), 5, 1, 1,
                instruction(4, 59), 2, 3, 0,
                instruction(4, 43), 1, 7, 0,
                instruction(5, 65), 5, 6, 3, 7);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsPointerAccessChainWithNonIntegerElement() {
        ByteBuffer code = module(8,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 30), 4, 1,
                instruction(4, 32), 2, 0, 4,
                instruction(4, 32), 5, 0, 1,
                instruction(4, 59), 2, 3, 0,
                instruction(4, 43), 4, 7, 0x3f800000,
                instruction(5, 67), 5, 6, 3, 7);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsForwardPointerDeclarationResolvedByPointerType() {
        ByteBuffer code = module(5,
                instruction(3, 39), 3, 12, // OpTypeForwardPointer %3 StorageBuffer
                instruction(3, 22), 2, 32, // OpTypeFloat %2
                instruction(4, 32), 3, 12, 2); // OpTypePointer %3 StorageBuffer %2

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void validatesDecorationGroupAndMemberTargetIds() {
        ByteBuffer valid = module(5,
                instruction(3, 22), 3, 32, // OpTypeFloat %3
                instruction(3, 30), 2, 3, // OpTypeStruct %2 %3
                instruction(2, 73), 1, // OpDecorationGroup %1
                instruction(3, 71), 1, 0, // OpDecorate %1 RelaxedPrecision
                instruction(3, 74), 1, 2, // OpGroupDecorate %1 %2
                instruction(4, 75), 1, 2, 0); // OpGroupMemberDecorate %1 %2 member 0
        assertDoesNotThrow(() -> SpirvIdReferences.validate(valid));

        ByteBuffer undefinedTarget = module(5,
                instruction(2, 73), 1,
                instruction(3, 74), 1, 4);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(undefinedTarget));
    }

    @Test
    void validatesDecorationEnumerantParameters() {
        ByteBuffer builtIn = module(2,
                instruction(2, 19), 1,
                instruction(4, 71), 1, 11, 0); // BuiltIn Position
        assertDoesNotThrow(() -> SpirvIdReferences.validate(builtIn));

        ByteBuffer alignment = module(2,
                instruction(2, 19), 1,
                instruction(4, 71), 1, 44, 16); // Alignment 16
        assertDoesNotThrow(() -> SpirvIdReferences.validate(alignment));

        ByteBuffer memberOffset = module(2,
                instruction(2, 19), 1,
                instruction(5, 72), 1, 0, 35, 16); // Member Offset 16
        assertDoesNotThrow(() -> SpirvIdReferences.validate(memberOffset));
    }

    @Test
    void validatesDecorationIdAndBitEnumParameters() {
        ByteBuffer alignmentId = module(3,
                instruction(3, 22), 2, 32,
                instruction(4, 71), 2, 46, 2); // AlignmentId %2
        assertDoesNotThrow(() -> SpirvIdReferences.validate(alignmentId));

        ByteBuffer fastMath = module(2,
                instruction(2, 19), 1,
                instruction(4, 71), 1, 40, 16); // FPFastMathMode Fast
        assertDoesNotThrow(() -> SpirvIdReferences.validate(fastMath));
    }

    @Test
    void rejectsMalformedDecorationParameters() {
        ByteBuffer missingParameter = module(2,
                instruction(2, 19), 1,
                instruction(3, 71), 1, 44); // Alignment requires a literal parameter
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(missingParameter));

        ByteBuffer unknownEnumerant = module(2,
                instruction(2, 19), 1,
                instruction(3, 71), 1, 0x7fffffff);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(unknownEnumerant));

        ByteBuffer unknownBit = module(2,
                instruction(4, 71), 1, 40, 0x40000000);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(unknownBit));
    }

    @Test
    void rejectsIncompleteGroupMemberDecorationPairs() {
        ByteBuffer code = module(5,
                instruction(2, 73), 1,
                instruction(3, 75), 1, 2);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void validatesMultipleGroupMemberDecorationPairs() {
        ByteBuffer code = module(8,
                instruction(3, 22), 2, 32,
                instruction(4, 30), 3, 2, 2,
                instruction(2, 73), 1,
                instruction(3, 75), 1, 3);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));

        ByteBuffer multiplePairs = module(9,
                instruction(3, 22), 2, 32,
                instruction(4, 30), 3, 2, 2,
                instruction(4, 30), 4, 2, 2,
                instruction(2, 73), 1,
                instruction(6, 75), 1, 3, 0, 4, 1);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(multiplePairs));
    }

    @Test
    void validatesEntryPointWithMultipleInterfaceIds() {
        ByteBuffer code = module(8,
                instruction(2, 17), 1,
                instruction(2, 19), 1,
                instruction(3, 33), 2, 1,
                instruction(5, 54), 1, 3, 0, 2,
                instruction(7, 15), 5, 3, 0x6e69616d, 0, 4, 6,
                instruction(3, 22), 4, 32,
                instruction(3, 22), 6, 32);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void validatesExtendedInstructionSetAndOperandIds() {
        ByteBuffer valid = module(5,
                instruction(4, 11), 1, 0x4c534c47, 0, // OpExtInstImport %1 "GLSL"
                instruction(2, 19), 2,
                instruction(5, 12), 2, 3, 1, 1); // OpExtInst %2 %3 %1 instruction 1
        assertDoesNotThrow(() -> SpirvIdReferences.validate(valid));

        ByteBuffer undefinedSet = module(5,
                instruction(2, 19), 2,
                instruction(5, 12), 2, 3, 4, 1);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(undefinedSet));
    }

    @Test
    void rejectsForwardPointerStorageClassMismatch() {
        ByteBuffer code = module(5,
                instruction(3, 39), 3, 12,
                instruction(3, 22), 2, 32,
                instruction(4, 32), 3, 2, 2);

        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsForwardPointerWithoutPointerTypeDefinition() {
        ByteBuffer code = module(5,
                instruction(3, 39), 3, 12,
                instruction(3, 22), 2, 32);

        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsForwardReferencedEntryPointInterfaceIds() {
        ByteBuffer code = module(5,
                instruction(2, 17), 1, // Shader capability
                instruction(2, 19), 1, // OpTypeVoid %1
                instruction(3, 33), 2, 1, // OpTypeFunction %2 %1
                instruction(5, 54), 1, 3, 0, 2, // OpFunction %3
                instruction(6, 15), 5, 3, 0x6e69616d, 0, 4, // OpEntryPoint GLCompute %3 "main" %4
                instruction(3, 22), 4, 32); // OpTypeFloat %4

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsUndefinedEntryPointInterfaceIds() {
        ByteBuffer code = module(6,
                instruction(2, 19), 1,
                instruction(3, 33), 2, 1,
                instruction(5, 54), 1, 3, 0, 2,
                instruction(6, 15), 5, 3, 0x6e69616d, 0, 5);

        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsForwardReferencedExecutionModeIdOperands() {
        ByteBuffer code = module(7,
                instruction(2, 17), 1, // Shader capability
                instruction(2, 19), 1,
                instruction(3, 33), 2, 1,
                instruction(5, 54), 1, 3, 0, 2,
                instruction(5, 15), 5, 3, 0x6e69616d, 0,
                instruction(6, 331), 3, 38, 4, 5, 6, // LocalSizeId has three ID parameters
                instruction(3, 22), 4, 32,
                instruction(3, 22), 5, 32,
                instruction(3, 22), 6, 32);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsFunctionOptNoneWithoutRequiredCapability() {
        ByteBuffer code = module(4,
                instruction(2, 19), 1,
                instruction(3, 33), 2, 1,
                instruction(5, 54), 1, 3, 65536, 2);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsFunctionOptNoneWithRequiredCapability() {
        ByteBuffer code = module(4,
                instruction(2, 17), 6094,
                instruction(2, 19), 1,
                instruction(3, 33), 2, 1,
                instruction(5, 54), 1, 3, 65536, 2);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void validatesLiteralExecutionModeParameters() {
        ByteBuffer code = module(2,
                instruction(2, 19), 1,
                instruction(6, 16), 1, 17, 8, 4, 2); // LocalSize 8, 4, 2

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsExecutionModeWithMissingEnumerantParameters() {
        ByteBuffer code = module(2,
                instruction(2, 19), 1,
                instruction(4, 16), 1, 17, 8); // LocalSize requires three literals

        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsUnknownExecutionModeEnumerant() {
        ByteBuffer code = module(2,
                instruction(2, 19), 1,
                instruction(3, 16), 1, 0x7fffffff);

        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsIdExecutionModeParametersInLiteralInstruction() {
        ByteBuffer code = module(5,
                instruction(2, 19), 1,
                instruction(5, 16), 1, 38, 2, 3); // LocalSizeId is not a literal mode

        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsLiteralExecutionModeParametersInIdInstruction() {
        ByteBuffer code = module(2,
                instruction(2, 19), 1,
                instruction(6, 331), 1, 17, 8, 4, 2); // LocalSize is not an ID mode

        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsExecutionModeIdWithMissingIdParameters() {
        ByteBuffer code = module(4,
                instruction(2, 19), 1,
                instruction(4, 331), 1, 38, 2); // LocalSizeId requires three IDs

        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void validatesSwitchWithThirtyTwoBitSelector() {
        ByteBuffer code = module(6,
                instruction(4, 21), 1, 32, 0, // OpTypeInt %1 32 0
                instruction(4, 43), 1, 3, 7, // OpConstant %1 %3 7
                instruction(2, 248), 4, // OpLabel %4
                instruction(2, 248), 5, // OpLabel %5
                instruction(5, 251), 3, 4, 7, 5); // OpSwitch %3 %4 7 %5

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void validatesSwitchWithSixtyFourBitSelector() {
        ByteBuffer code = module(6,
                instruction(4, 21), 1, 64, 0, // OpTypeInt %1 64 0
                instruction(5, 43), 1, 3, 7, 0, // OpConstant %1 %3 7
                instruction(2, 248), 4,
                instruction(2, 248), 5,
                instruction(6, 251), 3, 4, 7, 0, 5); // 64-bit literal then target

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsSwitchWithNonIntegerSelectorType() {
        ByteBuffer code = module(5,
                instruction(3, 22), 1, 32, // OpTypeFloat %1 32
                instruction(4, 43), 1, 3, 0, // OpConstant %1 %3 0
                instruction(2, 248), 4,
                instruction(4, 251), 3, 4); // OpSwitch selector has a floating-point type

        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsTruncatedSixtyFourBitSwitchLiteral() {
        ByteBuffer code = module(6,
                instruction(4, 21), 1, 64, 0,
                instruction(5, 43), 1, 3, 7, 0,
                instruction(2, 248), 4,
                instruction(2, 248), 5,
                instruction(5, 251), 3, 4, 7, 5);

        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsIncompletePhiValueBlockPairs() {
        ByteBuffer code = module(6,
                instruction(2, 19), 1,
                instruction(3, 33), 2, 1,
                instruction(4, 245), 1, 3, 4); // Missing the block id for the value

        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }


    @Test
    void validatesBranchAndConditionalBranchOperandLayouts() {
        ByteBuffer branch = module(5,
                instruction(2, 19), 1,
                instruction(2, 248), 3,
                instruction(2, 249), 3);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(branch));

        ByteBuffer conditionalWithoutWeights = module(5,
                instruction(2, 19), 1,
                instruction(3, 22), 2, 32,
                instruction(2, 248), 3,
                instruction(2, 248), 4,
                instruction(4, 250), 2, 3, 4);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(conditionalWithoutWeights));

        ByteBuffer conditionalWithWeights = module(5,
                instruction(2, 19), 1,
                instruction(3, 22), 2, 32,
                instruction(2, 248), 3,
                instruction(2, 248), 4,
                instruction(6, 250), 2, 3, 4, 1, 1);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(conditionalWithWeights));

        ByteBuffer conditionalWithOneWeight = module(5,
                instruction(2, 19), 1,
                instruction(3, 22), 2, 32,
                instruction(2, 248), 3,
                instruction(2, 248), 4,
                instruction(5, 250), 2, 3, 4, 1);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(conditionalWithOneWeight));
    }


    @Test
    void validatesMemoryInstructionsThroughOperandGrammar() {
        ByteBuffer valid = module(8,
                instruction(8, 10), 1599492179, 1599227979, 1802270070, 1834970721,
                1919905125, 1869438841, 7103844,
                instruction(2, 17), 5345,
                instruction(3, 14), 0, 3,
                instruction(3, 22), 1, 32, // OpTypeFloat %1 32
                instruction(4, 32), 2, 12, 1, // OpTypePointer %2 StorageBuffer %1
                instruction(4, 59), 2, 3, 12, // OpVariable %2 %3 StorageBuffer
                instruction(6, 61), 1, 4, 3, 2, 16, // OpLoad %1 %4 %3 Aligned 16
                instruction(5, 62), 3, 4, 2, 16); // OpStore %3 %4 Aligned 16
        assertDoesNotThrow(() -> SpirvIdReferences.validate(valid));

        ByteBuffer missingAlignment = module(8,
                instruction(3, 22), 1, 32,
                instruction(4, 32), 2, 12, 1,
                instruction(4, 59), 2, 3, 12,
                instruction(5, 61), 1, 4, 3, 2); // Aligned requires a literal
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(missingAlignment));
    }

    @Test
    void validatesAccessChainAndArrayLengthOperandLayouts() {
        ByteBuffer accessChain = module(9,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(3, 30), 4, 2,
                instruction(4, 32), 3, 12, 4,
                instruction(4, 59), 3, 5, 12,
                instruction(4, 43), 1, 7, 0,
                instruction(4, 32), 6, 12, 2,
                instruction(5, 65), 6, 8, 5, 7);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(accessChain));

        ByteBuffer arrayLength = module(8,
                instruction(3, 22), 1, 32,
                instruction(4, 32), 2, 12, 1,
                instruction(4, 59), 2, 3, 12,
                instruction(4, 21), 4, 32, 0,
                instruction(5, 68), 4, 5, 3, 0);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(arrayLength));
    }


    @Test
    void validatesMemoryAccessScopeIdParameters() {
        ByteBuffer valid = module(8,
                instruction(8, 10), 1599492179, 1599227979, 1802270070, 1834970721,
                1919905125, 1869438841, 7103844,
                instruction(2, 17), 5345,
                instruction(3, 14), 0, 3,
                instruction(3, 22), 1, 32,
                instruction(4, 32), 2, 12, 1,
                instruction(4, 59), 2, 3, 12,
                instruction(4, 21), 4, 32, 0,
                instruction(4, 43), 4, 5, 1,
                instruction(6, 61), 1, 6, 3, 8, 5); // MakePointerAvailable %5
        assertDoesNotThrow(() -> SpirvIdReferences.validate(valid));

        ByteBuffer undefinedScope = module(8,
                instruction(8, 10), 1599492179, 1599227979, 1802270070, 1834970721,
                1919905125, 1869438841, 7103844,
                instruction(2, 17), 5345,
                instruction(3, 14), 0, 3,
                instruction(3, 22), 1, 32,
                instruction(4, 32), 2, 12, 1,
                instruction(4, 59), 2, 3, 12,
                instruction(6, 61), 1, 6, 3, 8, 7);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(undefinedScope));
    }


    @Test
    void validatesScopeParametersAcrossBothCopyMemoryAccessMasks() {
        ByteBuffer valid = module(9,
                instruction(2, 17), 5345,
                instruction(3, 14), 0, 3,
                instruction(3, 22), 1, 32,
                instruction(4, 32), 2, 12, 1,
                instruction(4, 59), 2, 3, 12,
                instruction(4, 59), 2, 4, 12,
                instruction(4, 21), 5, 32, 0,
                instruction(4, 43), 5, 6, 1,
                instruction(4, 43), 5, 7, 1,
                instruction(7, 63), 3, 4, 8, 6, 16, 7);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(valid));

        ByteBuffer invalidSecondScope = module(9,
                instruction(2, 17), 5345,
                instruction(3, 14), 0, 3,
                instruction(3, 22), 1, 32,
                instruction(4, 32), 2, 12, 1,
                instruction(4, 59), 2, 3, 12,
                instruction(4, 59), 2, 4, 12,
                instruction(4, 21), 5, 32, 0,
                instruction(4, 43), 5, 6, 1,
                instruction(3, 1), 5, 7,
                instruction(8, 63), 3, 4, 8, 6, 16, 7);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(invalidSecondScope));
    }

    @Test
    void validatesScopeParametersAcrossBothCopyMemorySizedAccessMasks() {
        ByteBuffer valid = module(10,
                instruction(2, 17), 5345,
                instruction(3, 14), 0, 3,
                instruction(3, 22), 1, 32,
                instruction(4, 32), 2, 12, 1,
                instruction(4, 59), 2, 3, 12,
                instruction(4, 59), 2, 4, 12,
                instruction(4, 21), 5, 32, 0,
                instruction(4, 43), 5, 6, 1,
                instruction(4, 43), 5, 7, 1,
                instruction(4, 43), 5, 8, 4,
                instruction(8, 64), 3, 4, 8, 8, 6, 16, 7);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(valid));

        ByteBuffer invalidSecondScope = module(10,
                instruction(2, 17), 5345,
                instruction(3, 14), 0, 3,
                instruction(3, 22), 1, 32,
                instruction(4, 32), 2, 12, 1,
                instruction(4, 59), 2, 3, 12,
                instruction(4, 59), 2, 4, 12,
                instruction(4, 21), 5, 32, 0,
                instruction(4, 43), 5, 6, 1,
                instruction(4, 1), 5, 7,
                instruction(4, 43), 5, 8, 4,
                instruction(8, 64), 3, 4, 8, 8, 6, 16, 7);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(invalidSecondScope));
    }

    @Test
    void validatesMemoryAccessScopeParameterConstants() {
        ByteBuffer nonConstantScope = module(8,
                instruction(8, 10), 1599492179, 1599227979, 1802270070, 1834970721,
                1919905125, 1869438841, 7103844,
                instruction(2, 17), 5345,
                instruction(3, 14), 0, 3,
                instruction(3, 22), 1, 32,
                instruction(4, 32), 2, 12, 1,
                instruction(4, 59), 2, 3, 12,
                instruction(4, 21), 4, 32, 0,
                instruction(3, 1), 4, 5,
                instruction(6, 61), 1, 6, 3, 8, 5);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(nonConstantScope));

        ByteBuffer unknownScope = module(8,
                instruction(8, 10), 1599492179, 1599227979, 1802270070, 1834970721,
                1919905125, 1869438841, 7103844,
                instruction(2, 17), 5345,
                instruction(3, 14), 0, 3,
                instruction(3, 22), 1, 32,
                instruction(4, 32), 2, 12, 1,
                instruction(4, 59), 2, 3, 12,
                instruction(4, 21), 4, 32, 0,
                instruction(4, 43), 4, 5, 7,
                instruction(6, 61), 1, 6, 3, 8, 5);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(unknownScope));

        ByteBuffer specializationScope = module(8,
                instruction(8, 10), 1599492179, 1599227979, 1802270070, 1834970721,
                1919905125, 1869438841, 7103844,
                instruction(2, 17), 5345,
                instruction(3, 14), 0, 3,
                instruction(3, 22), 1, 32,
                instruction(4, 32), 2, 12, 1,
                instruction(4, 59), 2, 3, 12,
                instruction(4, 21), 4, 32, 0,
                instruction(4, 50), 4, 5, 7,
                instruction(6, 61), 1, 6, 3, 8, 5);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(specializationScope));
    }


    @Test
    void validatesFunctionAndStructuredControlFlowInstructions() {
        ByteBuffer function = module(10,
                instruction(2, 19), 1, // OpTypeVoid %1
                instruction(3, 33), 2, 1, // OpTypeFunction %2 %1
                instruction(5, 54), 1, 3, 0, 2, // OpFunction %1 %3 None %2
                instruction(2, 248), 4, // OpLabel %4
                instruction(4, 57), 1, 5, 3, // OpFunctionCall %1 %5 %3
                instruction(2, 254), 5, // OpReturnValue %5
                instruction(1, 56)); // OpFunctionEnd
        assertDoesNotThrow(() -> SpirvIdReferences.validate(function));

        ByteBuffer structuredControl = module(10,
                instruction(2, 19), 1,
                instruction(3, 33), 2, 1,
                instruction(5, 54), 1, 3, 0, 2,
                instruction(2, 248), 4,
                instruction(2, 248), 6,
                instruction(2, 248), 7,
                instruction(3, 247), 6, 0, // OpSelectionMerge %6 None
                instruction(5, 246), 6, 7, 8, 4, // OpLoopMerge %6 %7 DependencyLength 4
                instruction(1, 56));
        assertDoesNotThrow(() -> SpirvIdReferences.validate(structuredControl));
    }


    @Test
    void validatesLoopControlEnumerantParameters() {
        ByteBuffer missingDependencyLength = module(8,
                instruction(2, 19), 1,
                instruction(3, 33), 2, 1,
                instruction(5, 54), 1, 3, 0, 2,
                instruction(2, 248), 4,
                instruction(4, 246), 5, 6, 8);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(missingDependencyLength));
    }


    @Test
    void validatesCopyMemoryOptionalAccessOperands() {
        ByteBuffer copyMemory = module(10,
                instruction(3, 22), 1, 32,
                instruction(4, 32), 2, 12, 1,
                instruction(4, 59), 2, 3, 12,
                instruction(4, 59), 2, 4, 12,
                instruction(7, 63), 3, 4, 2, 16, 2, 16);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(copyMemory));

        ByteBuffer copyMemorySized = module(10,
                instruction(3, 22), 1, 32,
                instruction(4, 32), 2, 12, 1,
                instruction(4, 59), 2, 3, 12,
                instruction(4, 59), 2, 4, 12,
                instruction(4, 21), 5, 32, 0,
                instruction(4, 43), 5, 6, 4,
                instruction(6, 64), 3, 4, 6, 2, 16);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(copyMemorySized));
    }


    @Test
    void rejectsUndefinedResultTypeForGrammarParsedInstruction() {
        ByteBuffer code = module(8,
                instruction(3, 22), 1, 32,
                instruction(4, 32), 2, 12, 1,
                instruction(4, 59), 2, 3, 12,
                instruction(4, 61), 7, 4, 3);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsOutOfBoundReference() {
        ByteBuffer code = module(4,
                instruction(4, 23), 2, 4, 4); // %4 equals the exclusive id bound

        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void validatesInBoundsPointerAccessChainUsingItsDistinctOpcode() {
        ByteBuffer code = module(10,
                instruction(3, 22), 1, 32,
                instruction(4, 32), 2, 12, 1,
                instruction(4, 59), 2, 3, 12,
                instruction(4, 21), 4, 32, 0,
                instruction(4, 43), 4, 5, 0,
                instruction(5, 70), 2, 6, 3, 5);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }


    @Test
    void rejectsAccessChainWithOutOfRangeStructMemberIndex() {
        ByteBuffer code = module(9,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(3, 30), 4, 1,
                instruction(4, 32), 3, 12, 4,
                instruction(4, 59), 3, 5, 12,
                instruction(4, 43), 1, 7, 1,
                instruction(4, 32), 6, 12, 1,
                instruction(5, 65), 6, 8, 5, 7);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsAccessChainWhenResultPointeeDoesNotMatchTraversedType() {
        ByteBuffer code = module(10,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(3, 30), 4, 1,
                instruction(4, 32), 3, 12, 4,
                instruction(4, 59), 3, 5, 12,
                instruction(4, 43), 1, 7, 0,
                instruction(4, 32), 6, 12, 2,
                instruction(5, 65), 6, 8, 5, 7);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsAccessChainThroughArrayElement() {
        ByteBuffer code = module(10,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(4, 43), 1, 3, 4,
                instruction(4, 28), 4, 2, 3,
                instruction(4, 32), 5, 12, 4,
                instruction(4, 59), 5, 6, 12,
                instruction(4, 43), 1, 7, 2,
                instruction(4, 32), 8, 12, 2,
                instruction(5, 65), 8, 9, 6, 7);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsOutOfRangeConstantArrayIndex() {
        ByteBuffer code = module(12,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(4, 43), 1, 3, 2,
                instruction(4, 28), 4, 2, 3,
                instruction(4, 32), 5, 12, 4,
                instruction(4, 59), 5, 6, 12,
                instruction(4, 43), 1, 7, 2,
                instruction(4, 32), 8, 12, 2,
                instruction(5, 65), 8, 9, 6, 7);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsOutOfRangeConstantVectorIndex() {
        ByteBuffer code = module(12,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(4, 23), 3, 2, 3,
                instruction(4, 32), 4, 12, 3,
                instruction(4, 59), 4, 5, 12,
                instruction(4, 43), 1, 6, 3,
                instruction(4, 32), 7, 12, 2,
                instruction(5, 65), 7, 8, 5, 6);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsAccessChainThroughMatrixColumnAndVectorComponent() {
        ByteBuffer code = module(14,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(4, 23), 3, 2, 4,
                instruction(4, 24), 4, 3, 3,
                instruction(4, 32), 5, 12, 4,
                instruction(4, 59), 5, 6, 12,
                instruction(4, 43), 1, 7, 1,
                instruction(4, 32), 8, 12, 2,
                instruction(6, 65), 8, 9, 6, 7, 7);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsNegativeSignedArrayLength() {
        ByteBuffer code = module(5,
                instruction(4, 21), 1, 32, 1,
                instruction(3, 22), 2, 32,
                instruction(4, 43), 1, 3, -1,
                instruction(4, 28), 4, 2, 3);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsNegativeSignedAccessChainIndex() {
        ByteBuffer code = module(11,
                instruction(4, 21), 1, 32, 1,
                instruction(3, 22), 2, 32,
                instruction(4, 43), 1, 3, 2,
                instruction(4, 28), 4, 2, 3,
                instruction(4, 32), 5, 12, 4,
                instruction(4, 59), 5, 6, 12,
                instruction(4, 43), 1, 7, -1,
                instruction(4, 32), 8, 12, 2,
                instruction(5, 65), 8, 9, 6, 7);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsDynamicIntegerIndexIntoArray() {
        ByteBuffer code = module(11,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(4, 43), 1, 3, 4,
                instruction(4, 28), 4, 2, 3,
                instruction(4, 32), 5, 12, 4,
                instruction(4, 59), 5, 6, 12,
                instruction(3, 45), 1, 7,
                instruction(4, 32), 8, 12, 2,
                instruction(5, 65), 8, 9, 6, 7);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void validatesPtrAccessChainAggregateTraversalAfterElementOperand() {
        ByteBuffer code = module(12,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(4, 43), 1, 3, 4,
                instruction(4, 28), 4, 2, 3,
                instruction(4, 32), 5, 12, 4,
                instruction(4, 59), 5, 6, 12,
                instruction(4, 43), 1, 7, 0,
                instruction(4, 43), 1, 8, 2,
                instruction(4, 32), 9, 12, 2,
                instruction(6, 67), 9, 10, 6, 7, 8);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsPtrAccessChainWithMismatchedAggregateResultType() {
        ByteBuffer code = module(12,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(4, 43), 1, 3, 4,
                instruction(4, 28), 4, 2, 3,
                instruction(4, 32), 5, 12, 4,
                instruction(4, 59), 5, 6, 12,
                instruction(4, 43), 1, 7, 0,
                instruction(4, 43), 1, 8, 2,
                instruction(4, 32), 9, 12, 4,
                instruction(6, 67), 9, 10, 6, 7, 8);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsVectorWithNonScalarComponentType() {
        ByteBuffer code = module(8,
                instruction(3, 22), 1, 32,
                instruction(4, 23), 2, 1, 2,
                instruction(4, 23), 3, 2, 3);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsMatrixWithIntegerColumnComponents() {
        ByteBuffer code = module(8,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 23), 2, 1, 2,
                instruction(4, 24), 3, 2, 2);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsVectorWithInvalidComponentCount() {
        ByteBuffer code = module(6,
                instruction(3, 22), 1, 32,
                instruction(4, 23), 2, 1, 1);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsArrayElementThatIsNotAType() {
        ByteBuffer code = module(7,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 43), 1, 2, 4,
                instruction(4, 28), 3, 2, 2);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsStructMemberThatIsNotAType() {
        ByteBuffer code = module(6,
                instruction(3, 22), 1, 32,
                instruction(4, 43), 1, 3, 0,
                instruction(3, 30), 2, 3);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsPointerPointeeThatIsNotAType() {
        ByteBuffer code = module(5,
                instruction(3, 22), 1, 32,
                instruction(4, 43), 1, 2, 0,
                instruction(4, 32), 3, 12, 2);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsFunctionSignatureMembersThatAreNotTypes() {
        ByteBuffer code = module(6,
                instruction(3, 22), 1, 32,
                instruction(4, 43), 1, 3, 0,
                instruction(4, 33), 2, 1, 3);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsSampledImageThatDoesNotReferenceAnImageType() {
        ByteBuffer code = module(5,
                instruction(3, 22), 1, 32,
                instruction(3, 27), 2, 1);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageWithNonScalarSampledType() {
        ByteBuffer code = module(7,
                instruction(3, 22), 1, 32,
                instruction(4, 43), 1, 2, 0,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 1, 0);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsImageAndSampledImageTypeReferences() {
        ByteBuffer code = module(5,
                instruction(3, 22), 1, 32,
                instruction(9, 25), 2, 1, 1, 0, 0, 0, 1, 0,
                instruction(3, 27), 3, 2);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageWithOutOfRangeDepthAndBooleanOperands() {
        ByteBuffer invalidDepth = module(4,
                instruction(3, 22), 1, 32,
                instruction(9, 25), 2, 1, 1, 3, 0, 0, 1, 0);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(invalidDepth));

        ByteBuffer invalidArrayed = module(4,
                instruction(3, 22), 1, 32,
                instruction(9, 25), 2, 1, 1, 0, 2, 0, 1, 0);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(invalidArrayed));

        ByteBuffer invalidMultisampled = module(4,
                instruction(3, 22), 1, 32,
                instruction(9, 25), 2, 1, 1, 0, 0, 2, 1, 0);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(invalidMultisampled));

        ByteBuffer invalidSampled = module(4,
                instruction(3, 22), 1, 32,
                instruction(9, 25), 2, 1, 1, 0, 0, 0, 3, 0);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(invalidSampled));
    }

    @Test
    void validatesOptionalImageAccessQualifier() {
        ByteBuffer validReadOnly = module(5,
                instruction(2, 17), 6,
                instruction(3, 22), 1, 32,
                instruction(10, 25), 2, 1, 0, 0, 0, 0, 2, 0, 1);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(validReadOnly));

        ByteBuffer validReadWrite = module(5,
                instruction(2, 17), 6,
                instruction(2, 17), 14,
                instruction(3, 22), 1, 32,
                instruction(10, 25), 2, 1, 0, 0, 0, 0, 2, 0, 2);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(validReadWrite));

        ByteBuffer missingKernel = module(4,
                instruction(3, 22), 1, 32,
                instruction(10, 25), 2, 1, 0, 0, 0, 0, 2, 0, 1);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(missingKernel));

        ByteBuffer missingImageReadWrite = module(4,
                instruction(3, 22), 1, 32,
                instruction(10, 25), 2, 1, 0, 0, 0, 0, 2, 0, 2);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(missingImageReadWrite));

        ByteBuffer invalid = module(4,
                instruction(3, 22), 1, 32,
                instruction(10, 25), 2, 1, 0, 0, 0, 2, 0, 3);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(invalid));
    }

    @Test
    void enforcesAccessQualifierForSparseImageReads() {
        ByteBuffer readOnly = module(12,
                instruction(2, 17), 6,
                instruction(2, 17), 41,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(4, 30), 3, 1, 2,
                instruction(10, 25), 4, 2, 1, 0, 0, 0, 2, 3, 0,
                instruction(4, 32), 5, 0, 4,
                instruction(4, 59), 5, 6, 0,
                instruction(4, 43), 1, 7, 0,
                instruction(4, 23), 9, 1, 2,
                instruction(5, 44), 9, 10, 7, 7,
                instruction(4, 61), 4, 11, 6,
                instruction(5, 320), 3, 8, 11, 10);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(readOnly));

        ByteBuffer writeOnly = module(12,
                instruction(2, 17), 6,
                instruction(2, 17), 41,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(4, 30), 3, 1, 2,
                instruction(10, 25), 4, 2, 1, 0, 0, 0, 2, 3, 1,
                instruction(4, 32), 5, 0, 4,
                instruction(4, 59), 5, 6, 0,
                instruction(4, 43), 1, 7, 0,
                instruction(4, 23), 9, 1, 2,
                instruction(5, 44), 9, 10, 7, 7,
                instruction(4, 61), 4, 11, 6,
                instruction(5, 320), 3, 8, 11, 10);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(writeOnly));
    }

    @Test
    void acceptsSignExtendForSparseImageReadTexelMember() {
        ByteBuffer code = module(13,
                instruction(2, 17), 41,
                instruction(2, 17), 6,
                instruction(4, 21), 1, 32, 1,
                instruction(4, 23), 2, 1, 2,
                instruction(4, 30), 3, 1, 1,
                instruction(10, 25), 4, 1, 1, 0, 0, 0, 2, 24, 0,
                instruction(4, 32), 5, 0, 4,
                instruction(4, 59), 5, 6, 0,
                instruction(4, 43), 1, 7, 0,
                instruction(4, 23), 8, 1, 2,
                instruction(5, 44), 8, 9, 7, 7,
                instruction(4, 61), 4, 10, 6,
                instruction(6, 320), 3, 11, 10, 9, 0x1000);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void validatesEverySparseImageReadImageOperandId() {
        ByteBuffer valid = moduleWithVersion(0x00010500, 16,
                instruction(2, 17), 6,
                instruction(2, 17), 41,
                instruction(2, 17), 5345,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(4, 30), 3, 1, 2,
                instruction(10, 25), 4, 2, 1, 0, 0, 1, 2, 3, 0,
                instruction(4, 32), 5, 0, 4,
                instruction(4, 59), 5, 6, 0,
                instruction(4, 43), 1, 7, 0,
                instruction(4, 23), 9, 1, 2,
                instruction(5, 44), 9, 10, 7, 7,
                instruction(4, 61), 4, 11, 6,
                instruction(4, 43), 1, 12, 0,
                instruction(4, 43), 1, 14, 1,
                instruction(8, 320), 3, 8, 11, 10, 0x640, 12, 14);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(valid));

        ByteBuffer invalidScopeType = moduleWithVersion(0x00010500, 16,
                instruction(2, 17), 41,
                instruction(2, 17), 5345,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(4, 30), 3, 1, 2,
                instruction(10, 25), 4, 2, 1, 0, 0, 1, 2, 3, 0,
                instruction(4, 32), 5, 0, 4,
                instruction(4, 59), 5, 6, 0,
                instruction(4, 43), 1, 7, 0,
                instruction(4, 23), 9, 1, 2,
                instruction(5, 44), 9, 10, 7, 7,
                instruction(4, 61), 4, 11, 6,
                instruction(4, 43), 1, 12, 0,
                instruction(4, 43), 2, 13, 0,
                instruction(8, 320), 3, 8, 11, 10, 0x640, 12, 13);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(invalidScopeType));
    }

    @Test
    void rejectsMakeTexelAvailableOnSparseImageRead() {
        ByteBuffer code = moduleWithVersion(0x00010500, 16,
                instruction(2, 17), 6,
                instruction(2, 17), 41,
                instruction(2, 17), 5345,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(4, 30), 3, 1, 2,
                instruction(10, 25), 4, 2, 1, 0, 0, 0, 2, 3, 0,
                instruction(4, 32), 5, 0, 4,
                instruction(4, 59), 5, 6, 0,
                instruction(4, 43), 1, 7, 0,
                instruction(4, 23), 9, 1, 2,
                instruction(5, 44), 9, 10, 7, 7,
                instruction(4, 61), 4, 11, 6,
                instruction(4, 43), 1, 12, 0,
                instruction(8, 320), 3, 8, 11, 10, 0x500, 12);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void validatesSparseImageReadResultAndCoordinateTypes() {
        ByteBuffer missingCapability = module(12,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(4, 30), 3, 1, 2,
                instruction(10, 25), 4, 2, 1, 0, 0, 0, 2, 3, 0,
                instruction(4, 32), 5, 0, 4,
                instruction(4, 59), 5, 6, 0,
                instruction(4, 43), 1, 7, 0,
                instruction(4, 23), 9, 1, 2,
                instruction(5, 44), 9, 10, 7, 7,
                instruction(4, 61), 4, 11, 6,
                instruction(5, 320), 3, 8, 11, 10);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(missingCapability));

        ByteBuffer malformedResult = module(12,
                instruction(2, 17), 41,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(3, 30), 3, 1, // Only one struct member
                instruction(10, 25), 4, 2, 1, 0, 0, 0, 2, 3, 0,
                instruction(4, 32), 5, 0, 4,
                instruction(4, 59), 5, 6, 0,
                instruction(4, 43), 1, 7, 0,
                instruction(4, 23), 9, 1, 2,
                instruction(5, 44), 9, 10, 7, 7,
                instruction(4, 61), 4, 11, 6,
                instruction(5, 320), 3, 8, 11, 10);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(malformedResult));

        ByteBuffer mismatchedCoordinate = module(12,
                instruction(2, 17), 41,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(4, 30), 3, 1, 2,
                instruction(10, 25), 4, 2, 1, 0, 0, 0, 2, 3, 0,
                instruction(4, 32), 5, 0, 4,
                instruction(4, 59), 5, 6, 0,
                instruction(4, 43), 1, 7, 0,
                instruction(4, 23), 9, 1, 3,
                instruction(5, 44), 9, 10, 7, 7, 7,
                instruction(4, 61), 4, 11, 6,
                instruction(5, 320), 3, 8, 11, 10);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(mismatchedCoordinate));
    }

    @Test
    void enforcesSubpassDataImageConstraints() {
        ByteBuffer invalidSampled = module(4,
                instruction(3, 22), 1, 32,
                instruction(9, 25), 2, 1, 6, 0, 0, 0, 1, 0);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(invalidSampled));

        ByteBuffer invalidFormat = module(4,
                instruction(3, 22), 1, 32,
                instruction(9, 25), 2, 1, 6, 0, 0, 0, 2, 1);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(invalidFormat));

        ByteBuffer valid = module(4,
                instruction(3, 22), 1, 32,
                instruction(9, 25), 2, 1, 6, 0, 0, 0, 2, 0);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(valid));
    }

    @Test
    void appliesBufferSampledImageRestrictionOnlyInSpirv16() {
        ByteBuffer bufferImage = moduleWithVersion(0x00010500, 4,
                instruction(3, 22), 1, 32,
                instruction(9, 25), 2, 1, 5, 0, 0, 0, 1, 0,
                instruction(3, 27), 3, 2);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(bufferImage));

        ByteBuffer bufferImage16 = module(4,
                instruction(3, 22), 1, 32,
                instruction(9, 25), 2, 1, 5, 0, 0, 0, 1, 0,
                instruction(3, 27), 3, 2);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(bufferImage16));
    }

    @Test
    void rejectsUnsupportedImageDimensionAndMalformedImageInstructionShape() {
        ByteBuffer invalidDimension = module(4,
                instruction(3, 22), 1, 32,
                instruction(9, 25), 2, 1, 7, 0, 0, 0, 1, 0);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(invalidDimension));

        ByteBuffer missingImageOperand = module(4,
                instruction(8, 25), 2, 1, 1, 0, 0, 0, 1);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(missingImageOperand));

        ByteBuffer extraImageOperand = module(4,
                instruction(11, 25), 2, 1, 1, 0, 0, 0, 1, 0, 0, 0);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(extraImageOperand));
    }

    @Test
    void enforcesTileImageDataExtensionTypeConstraints() {
        ByteBuffer voidSampledType = module(3,
                instruction(2, 19), 1,
                instruction(9, 25), 2, 1, 4173, 0, 0, 0, 2, 0);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(voidSampledType));

        ByteBuffer valid = module(3,
                instruction(3, 22), 1, 32,
                instruction(9, 25), 2, 1, 4173, 0, 0, 0, 2, 0);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(valid));

        ByteBuffer nonzeroDepth = module(3,
                instruction(3, 22), 1, 32,
                instruction(9, 25), 2, 1, 4173, 1, 0, 0, 2, 0);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(nonzeroDepth));

        ByteBuffer arrayed = module(3,
                instruction(3, 22), 1, 32,
                instruction(9, 25), 2, 1, 4173, 0, 1, 0, 2, 0);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(arrayed));
    }
    @Test
    void acceptsSampledImageBuiltFromMatchingImageAndSamplerObjects() {
        ByteBuffer code = module(9,
                instruction(3, 22), 1, 32,
                instruction(9, 25), 2, 1, 1, 0, 0, 0, 1, 0,
                instruction(2, 26), 3,
                instruction(3, 27), 4, 2,
                instruction(3, 1), 2, 5,
                instruction(3, 1), 3, 6,
                instruction(5, 86), 4, 7, 5, 6);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsSampledImageBuiltWithNonSamplerObject() {
        ByteBuffer code = module(8,
                instruction(3, 22), 1, 32,
                instruction(9, 25), 2, 1, 1, 0, 0, 0, 1, 0,
                instruction(3, 27), 3, 2,
                instruction(3, 1), 2, 4,
                instruction(3, 1), 1, 5,
                instruction(5, 86), 3, 6, 4, 5);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsImageReadWithMatchingStorageImageAndCoordinateTypes() {
        ByteBuffer code = module(8,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(5, 98), 2, 7, 5, 6);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageReadFromSampledOnlyImage() {
        ByteBuffer code = module(8,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 1, 0,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(5, 98), 2, 7, 5, 6);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageReadWithMismatchedResultComponentType() {
        ByteBuffer code = module(8,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(5, 98), 1, 7, 5, 6);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsImageWriteWithMatchingStorageImageAndTexelTypes() {
        ByteBuffer code = module(10,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(4, 23), 9, 2, 4,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 9, 7,
                instruction(4, 99), 5, 6, 7);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsZeroExtendBeforeSpirv14() {
        ByteBuffer code = moduleWithVersion(0x00010300, 10,
                instruction(2, 17), 49,
                instruction(4, 21), 1, 32, 0,
                instruction(9, 25), 3, 1, 1, 0, 0, 0, 2, 24,
                instruction(4, 23), 4, 1, 2,
                instruction(4, 23), 9, 1, 4,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 9, 7,
                instruction(5, 99), 5, 6, 7, 8192);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsNontemporalBeforeSpirv16() {
        ByteBuffer code = moduleWithVersion(0x00010500, 9,
                instruction(4, 21), 1, 32, 0,
                instruction(9, 25), 3, 1, 1, 0, 0, 0, 2, 2,
                instruction(4, 23), 4, 1, 4,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(6, 98), 4, 7, 5, 6, 16384);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsImageReadWithZeroExtendOnUnsignedTexels() {
        ByteBuffer code = moduleWithVersion(0x00010400, 10,
                instruction(2, 17), 49,
                instruction(4, 21), 1, 32, 0,
                instruction(9, 25), 3, 1, 1, 0, 0, 0, 2, 24,
                instruction(4, 23), 4, 1, 2,
                instruction(4, 23), 9, 1, 4,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 9, 7,
                instruction(6, 98), 1, 8, 5, 6, 8192);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageReadWithZeroExtendOnSignedTexels() {
        ByteBuffer code = moduleWithVersion(0x00010400, 10,
                instruction(2, 17), 49,
                instruction(4, 21), 1, 32, 1,
                instruction(9, 25), 3, 1, 1, 0, 0, 0, 2, 24,
                instruction(4, 23), 4, 1, 2,
                instruction(4, 23), 9, 1, 4,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 9, 7,
                instruction(6, 98), 1, 8, 5, 6, 8192);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageWriteWithMismatchedTexelComponentType() {
        ByteBuffer code = module(9,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 1, 7,
                instruction(4, 99), 5, 6, 7);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageWriteToSubpassDataImage() {
        ByteBuffer code = module(9,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 6, 0, 0, 0, 2, 0,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 2, 7,
                instruction(4, 99), 5, 6, 7);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageCoordinatesWithUnsupportedScalarWidth() {
        ByteBuffer code = module(8,
                instruction(4, 21), 1, 64, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(5, 98), 2, 7, 5, 6);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsImageExtractionFromMatchingSampledImageObject() {
        ByteBuffer code = module(10,
                instruction(3, 22), 1, 32,
                instruction(9, 25), 2, 1, 1, 0, 0, 0, 1, 0,
                instruction(2, 26), 3,
                instruction(3, 27), 4, 2,
                instruction(3, 1), 2, 5,
                instruction(3, 1), 3, 6,
                instruction(5, 86), 4, 7, 5, 6,
                instruction(4, 100), 2, 8, 7);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageExtractionWithMismatchedImageType() {
        ByteBuffer code = module(11,
                instruction(3, 22), 1, 32,
                instruction(9, 25), 2, 1, 1, 0, 0, 0, 1, 0,
                instruction(9, 25), 3, 1, 2, 0, 0, 0, 1, 0,
                instruction(2, 26), 4,
                instruction(3, 27), 5, 2,
                instruction(3, 1), 2, 6,
                instruction(3, 1), 4, 7,
                instruction(5, 86), 5, 8, 6, 7,
                instruction(4, 100), 3, 9, 8);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageReadWithLodImageOperand() {
        ByteBuffer code = module(9,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 2, 8,
                instruction(7, 98), 2, 7, 5, 6, 2, 8);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageReadWithTwoGradientImageOperands() {
        ByteBuffer code = module(10,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 2, 8,
                instruction(3, 1), 2, 9,
                instruction(8, 98), 2, 7, 5, 6, 4, 8, 9);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsVulkanMemoryModelCapabilityWithoutVulkanMemoryModel() {
        ByteBuffer code = module(2,
                instruction(2, 17), 5345);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsVulkanMemoryModelWithoutCapability() {
        ByteBuffer code = module(2,
                instruction(3, 14), 0, 3);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsImageWriteWithParameterlessVolatileTexelOperand() {
        ByteBuffer code = module(9,
                instruction(2, 17), 5345,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 2, 7,
                instruction(5, 99), 5, 6, 7, 2048);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageReadWithMissingImageOperandId() {
        ByteBuffer code = module(9,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(6, 98), 2, 7, 5, 6, 2);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageReadWithUndefinedImageOperandId() {
        ByteBuffer code = module(9,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(7, 98), 2, 7, 5, 6, 2, 8);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageWriteWithUnknownImageOperandMaskBit() {
        ByteBuffer code = module(9,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 2, 7,
                instruction(5, 99), 5, 6, 7, 32768);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageReadCoordinateWithWrongDimensionComponentCount() {
        ByteBuffer code = module(8,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 2, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(5, 98), 2, 7, 5, 6);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsArrayedImageReadWithLayerCoordinate() {
        ByteBuffer code = module(8,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 1, 0, 2, 4,
                instruction(4, 23), 4, 1, 3,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(5, 98), 2, 7, 5, 6);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageReadWithBiasOperand() {
        ByteBuffer code = module(9,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 2, 8,
                instruction(7, 98), 2, 7, 5, 6, 1, 8);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsExplicitNoneImageOperandMask() {
        ByteBuffer code = module(8,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(6, 98), 2, 7, 5, 6, 0);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsMultisampledImageReadWithSampleOperand() {
        ByteBuffer code = module(9,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 1, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 1, 8,
                instruction(7, 98), 2, 7, 5, 6, 64, 8);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsMultisampledImageReadWithoutSampleOperand() {
        ByteBuffer code = module(8,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 1, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(5, 98), 2, 7, 5, 6);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsMakeTexelAvailableOnImageRead() {
        ByteBuffer code = module(9,
                instruction(2, 17), 5345,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 1, 8,
                instruction(7, 98), 2, 7, 5, 6, 256, 8);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsImageWriteWithTexelAvailabilityAndNonPrivateFlags() {
        ByteBuffer code = module(10,
                instruction(2, 17), 5345,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(4, 23), 9, 2, 4,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 9, 7,
                instruction(3, 1), 1, 8,
                instruction(6, 99), 5, 6, 7, 1280, 8);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageWriteWithNonIntegerMemoryScope() {
        ByteBuffer code = module(10,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(4, 23), 9, 2, 4,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 9, 7,
                instruction(3, 1), 2, 8,
                instruction(6, 99), 5, 6, 7, 1280, 8);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsImageWriteWithConstantTexelAvailabilityScope() {
        ByteBuffer code = moduleWithVersion(0x00010500, 10,
                instruction(2, 17), 5345,
                instruction(2, 17), 1,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(4, 23), 9, 2, 4,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 9, 7,
                instruction(4, 43), 1, 8, 2,
                instruction(6, 99), 5, 6, 7, 1280, 8);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsShaderCallTexelAvailabilityScopeWithRayTracingCapability() {
        ByteBuffer code = moduleWithVersion(0x00010500, 10,
                instruction(2, 17), 5345,
                instruction(2, 17), 1,
                instruction(2, 17), 4479,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(4, 23), 9, 2, 4,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 9, 7,
                instruction(4, 43), 1, 8, 6,
                instruction(6, 99), 5, 6, 7, 1280, 8);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsShaderCallTexelAvailabilityScopeWithoutRayTracingCapability() {
        ByteBuffer code = moduleWithVersion(0x00010500, 10,
                instruction(2, 17), 5345,
                instruction(2, 17), 1,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(4, 23), 9, 2, 4,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 9, 7,
                instruction(4, 43), 1, 8, 6,
                instruction(6, 99), 5, 6, 7, 1280, 8);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageWriteWithOutOfRangeConstantTexelAvailabilityScope() {
        ByteBuffer code = moduleWithVersion(0x00010500, 10,
                instruction(2, 17), 5345,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(4, 23), 9, 2, 4,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 9, 7,
                instruction(4, 43), 1, 8, 7,
                instruction(6, 99), 5, 6, 7, 1280, 8);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsDynamicTexelAvailabilityScopeWithShaderCapability() {
        ByteBuffer code = moduleWithVersion(0x00010500, 10,
                instruction(2, 17), 5345,
                instruction(2, 17), 1,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(4, 23), 9, 2, 4,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 9, 7,
                instruction(3, 1), 1, 8,
                instruction(6, 99), 5, 6, 7, 1280, 8);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsSpecializationConstantTexelScopeWithCooperativeMatrixNv() {
        ByteBuffer code = moduleWithVersion(0x00010500, 11,
                instruction(2, 17), 5345,
                instruction(2, 17), 1,
                instruction(2, 17), 5357,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(4, 23), 9, 2, 4,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 9, 7,
                instruction(3, 1), 1, 8,
                instruction(4, 50), 1, 10, 2,
                instruction(6, 99), 5, 6, 7, 1280, 10);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsDynamicTexelAvailabilityScopeWithCooperativeMatrixNv() {
        ByteBuffer code = moduleWithVersion(0x00010500, 10,
                instruction(2, 17), 5345,
                instruction(2, 17), 1,
                instruction(2, 17), 5357,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(4, 23), 9, 2, 4,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 9, 7,
                instruction(3, 1), 1, 8,
                instruction(6, 99), 5, 6, 7, 1280, 8);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsDynamicTexelAvailabilityScopeWithRayTracingCapability() {
        ByteBuffer code = moduleWithVersion(0x00010500, 10,
                instruction(2, 17), 5345,
                instruction(2, 17), 4479,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(4, 23), 9, 2, 4,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 9, 7,
                instruction(3, 1), 1, 8,
                instruction(6, 99), 5, 6, 7, 1280, 8);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsDynamicTexelAvailabilityScopeWithImplicitGeometryCapability() {
        ByteBuffer code = moduleWithVersion(0x00010500, 10,
                instruction(2, 17), 5345,
                instruction(2, 17), 2,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(4, 23), 9, 2, 4,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 9, 7,
                instruction(3, 1), 1, 8,
                instruction(6, 99), 5, 6, 7, 1280, 8);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsDynamicTexelAvailabilityScopeWithCooperativeMatrixNvAlone() {
        ByteBuffer code = moduleWithVersion(0x00010500, 10,
                instruction(2, 17), 5345,
                instruction(2, 17), 5357,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(4, 23), 9, 2, 4,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 9, 7,
                instruction(3, 1), 1, 8,
                instruction(6, 99), 5, 6, 7, 1280, 8);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsDynamicTexelAvailabilityScopeWithoutShaderCapability() {
        ByteBuffer code = moduleWithVersion(0x00010500, 10,
                instruction(2, 17), 5345,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(4, 23), 9, 2, 4,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 9, 7,
                instruction(3, 1), 1, 8,
                instruction(6, 99), 5, 6, 7, 1280, 8);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsImageReadWithTexelVisibilityAndNonPrivateFlags() {
        ByteBuffer code = module(9,
                instruction(2, 17), 5345,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 1, 8,
                instruction(7, 98), 2, 7, 5, 6, 1536, 8);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsNonPrivateTexelWithoutAvailabilityOrVisibilityOperand() {
        ByteBuffer code = module(9,
                instruction(2, 17), 5345,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 2, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 4, 7,
                instruction(5, 99), 5, 6, 7, 1024);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsTexelAvailabilityWithoutNonPrivateFlag() {
        ByteBuffer code = module(9,
                instruction(2, 17), 5345,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 1, 8,
                instruction(7, 99), 5, 6, 8, 256, 8);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageReadFromWriteOnlyImage() {
        ByteBuffer code = module(8,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(10, 25), 3, 2, 1, 0, 0, 0, 2, 4, 1,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(5, 98), 2, 7, 5, 6);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageWriteToReadOnlyImage() {
        ByteBuffer code = module(9,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(10, 25), 3, 2, 1, 0, 0, 0, 2, 4, 0,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 2, 7,
                instruction(4, 99), 5, 6, 7);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageReadWithUnknownFormatWithoutCapability() {
        ByteBuffer code = module(8,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 0,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(5, 98), 2, 7, 5, 6);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsImageReadWithUnknownFormatCapability() {
        ByteBuffer code = module(8,
                instruction(2, 17), 55,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 0,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(5, 98), 2, 7, 5, 6);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageWriteWithUnknownFormatWithoutCapability() {
        ByteBuffer code = module(9,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 0,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 2, 7,
                instruction(4, 99), 5, 6, 7);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsImageWriteWithUnknownFormatCapability() {
        ByteBuffer code = module(9,
                instruction(2, 17), 56,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 0,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 2, 7,
                instruction(4, 99), 5, 6, 7);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsExtendedImageFormatWithoutCapability() {
        ByteBuffer code = module(8,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 6,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(5, 98), 2, 7, 5, 6);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsExtendedImageFormatWithCapability() {
        ByteBuffer code = module(8,
                instruction(2, 17), 49,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 6,
                instruction(4, 23), 4, 1, 2,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(5, 98), 2, 7, 5, 6);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageFormatWithMismatchedSampledTypeCategory() {
        ByteBuffer integerTypeWithFloatFormat = module(3,
                instruction(4, 21), 1, 32, 0,
                instruction(9, 25), 2, 1, 1, 0, 0, 0, 1, 1);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(integerTypeWithFloatFormat));

        ByteBuffer floatTypeWithIntegerFormat = module(3,
                instruction(3, 22), 1, 32,
                instruction(9, 25), 2, 1, 1, 0, 0, 0, 1, 24);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(floatTypeWithIntegerFormat));
    }

    @Test
    void rejectsVoidSampledTypeWithKnownImageFormat() {
        ByteBuffer code = module(3,
                instruction(2, 19), 1,
                instruction(9, 25), 2, 1, 1, 0, 0, 0, 1, 1);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsImageFormatWithMatchingSampledTypeCategory() {
        ByteBuffer floatImage = module(3,
                instruction(3, 22), 1, 32,
                instruction(9, 25), 2, 1, 1, 0, 0, 0, 1, 1);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(floatImage));

        ByteBuffer integerImage = module(3,
                instruction(4, 21), 1, 32, 1,
                instruction(9, 25), 2, 1, 1, 0, 0, 0, 1, 24);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(integerImage));
    }

    @Test
    void rejectsUnsupportedCoreImageFormatEnumerant() {
        ByteBuffer code = module(5,
                instruction(4, 21), 1, 32, 0,
                instruction(9, 25), 2, 1, 1, 0, 0, 0, 2, 42);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }


    @Test
    void acceptsImageQuerySizeWithMatchingOneDimensionalResult() {
        ByteBuffer code = module(7,
                instruction(4, 21), 1, 32, 0,
                instruction(9, 25), 2, 1, 0, 0, 0, 1, 0, 0,
                instruction(3, 1), 2, 3,
                instruction(4, 104), 1, 4, 3);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsImageQuerySizeWithArrayLayerComponent() {
        ByteBuffer code = module(8,
                instruction(4, 21), 1, 32, 0,
                instruction(9, 25), 2, 1, 1, 1, 0, 1, 0, 0,
                instruction(4, 23), 3, 1, 2,
                instruction(3, 1), 2, 4,
                instruction(4, 104), 3, 5, 4);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageQuerySizeWithWrongResultDimension() {
        ByteBuffer code = module(8,
                instruction(4, 21), 1, 32, 0,
                instruction(9, 25), 2, 1, 1, 0, 0, 0, 1, 0,
                instruction(4, 23), 3, 1, 3,
                instruction(3, 1), 2, 4,
                instruction(4, 104), 3, 5, 4);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageQuerySizeWithNonIntegerResult() {
        ByteBuffer code = module(7,
                instruction(3, 22), 1, 32,
                instruction(9, 25), 2, 1, 0, 0, 0, 1, 0, 0,
                instruction(3, 1), 2, 3,
                instruction(4, 104), 1, 4, 3);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }


    @Test
    void acceptsImageQuerySizeLodWithIntegerLod() {
        ByteBuffer code = module(8,
                instruction(4, 21), 1, 32, 1,
                instruction(4, 23), 6, 1, 2,
                instruction(9, 25), 2, 1, 1, 0, 0, 0, 1, 0,
                instruction(3, 1), 2, 3,
                instruction(3, 1), 1, 4,
                instruction(5, 103), 6, 5, 3, 4);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageQuerySizeLodWithFloatLod() {
        ByteBuffer code = module(8,
                instruction(4, 21), 1, 32, 1,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 1, 1, 0, 0, 0, 1, 0,
                instruction(3, 1), 3, 4,
                instruction(3, 1), 2, 5,
                instruction(5, 103), 1, 6, 4, 5);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsImageQueryLevelsOnNonMultisampledImage() {
        ByteBuffer code = module(6,
                instruction(4, 21), 1, 32, 0,
                instruction(9, 25), 2, 1, 1, 0, 0, 0, 1, 0,
                instruction(3, 1), 2, 3,
                instruction(4, 106), 1, 4, 3);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageQueryLevelsOnMultisampledImage() {
        ByteBuffer code = module(6,
                instruction(4, 21), 1, 32, 0,
                instruction(9, 25), 2, 1, 1, 0, 1, 1, 0, 0,
                instruction(3, 1), 2, 3,
                instruction(4, 106), 1, 4, 3);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsImageQuerySamplesOnMultisampledImage() {
        ByteBuffer code = module(6,
                instruction(4, 21), 1, 32, 0,
                instruction(9, 25), 2, 1, 1, 0, 1, 1, 0, 0,
                instruction(3, 1), 2, 3,
                instruction(4, 107), 1, 4, 3);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageQuerySamplesOnNonMultisampledImage() {
        ByteBuffer code = module(6,
                instruction(4, 21), 1, 32, 0,
                instruction(9, 25), 2, 1, 1, 0, 0, 0, 1, 0,
                instruction(3, 1), 2, 3,
                instruction(4, 107), 1, 4, 3);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }


    @Test
    void acceptsImageQueryLodWithSampledImageAndMatchingCoordinates() {
        ByteBuffer code = module(13,
                instruction(3, 22), 1, 32,
                instruction(4, 23), 2, 1, 2,
                instruction(4, 23), 3, 1, 2,
                instruction(9, 25), 4, 1, 1, 0, 0, 0, 1, 0,
                instruction(2, 26), 5,
                instruction(3, 27), 6, 4,
                instruction(3, 1), 4, 7,
                instruction(3, 1), 5, 12,
                instruction(5, 86), 6, 8, 7, 12,
                instruction(3, 1), 3, 10,
                instruction(5, 105), 2, 9, 8, 10);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageQueryLodWithImageInsteadOfSampledImage() {
        ByteBuffer code = module(10,
                instruction(3, 22), 1, 32,
                instruction(4, 23), 2, 1, 2,
                instruction(9, 25), 3, 1, 1, 0, 0, 0, 1, 0,
                instruction(3, 1), 3, 4,
                instruction(5, 105), 2, 5, 4, 4);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageQueryLodWithWrongCoordinateDimension() {
        ByteBuffer code = module(12,
                instruction(3, 22), 1, 32,
                instruction(4, 23), 2, 1, 2,
                instruction(4, 23), 3, 1, 3,
                instruction(9, 25), 4, 1, 1, 0, 0, 0, 1, 0,
                instruction(2, 26), 5,
                instruction(3, 27), 6, 4,
                instruction(3, 1), 4, 7,
                instruction(5, 86), 6, 8, 7, 5,
                instruction(3, 1), 3, 10,
                instruction(5, 105), 2, 9, 8, 10);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }


    @Test
    void acceptsImageFetchWithIntegerCoordinates() {
        ByteBuffer code = module(13,
                instruction(4, 21), 1, 32, 1,
                instruction(4, 23), 2, 1, 4,
                instruction(4, 23), 3, 1, 2,
                instruction(9, 25), 4, 1, 1, 0, 0, 0, 1, 0,
                instruction(3, 1), 4, 5,
                instruction(3, 1), 3, 6,
                instruction(5, 95), 2, 7, 5, 6);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageFetchConstOffsetThatIsNotAConstantInstruction() {
        ByteBuffer code = module(10,
                instruction(4, 21), 1, 32, 1,
                instruction(4, 23), 2, 1, 2,
                instruction(4, 23), 8, 1, 4,
                instruction(9, 25), 4, 1, 1, 0, 0, 0, 1, 0,
                instruction(3, 1), 4, 5,
                instruction(3, 1), 2, 6,
                instruction(3, 1), 2, 7,
                instruction(6, 95), 8, 9, 5, 6, 0x8, 7);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageFetchConstOffsetWithWrongIntegerVectorShape() {
        ByteBuffer code = module(11,
                instruction(4, 21), 1, 32, 1,
                instruction(4, 23), 2, 1, 2,
                instruction(4, 23), 8, 1, 4,
                instruction(9, 25), 4, 1, 1, 0, 0, 0, 1, 0,
                instruction(3, 1), 4, 5,
                instruction(3, 1), 2, 6,
                instruction(4, 43), 1, 9, 0,
                instruction(6, 95), 8, 10, 5, 6, 0x8, 9);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageFetchWithFloatingPointCoordinates() {
        ByteBuffer code = module(13,
                instruction(4, 21), 1, 32, 1,
                instruction(3, 22), 8, 32,
                instruction(4, 23), 2, 1, 4,
                instruction(4, 23), 3, 8, 2,
                instruction(9, 25), 4, 1, 1, 0, 0, 0, 1, 0,
                instruction(3, 1), 4, 5,
                instruction(3, 1), 3, 6,
                instruction(5, 95), 2, 7, 5, 6);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageFetchWithCoordinateDimensionMismatch() {
        ByteBuffer code = module(13,
                instruction(4, 21), 1, 32, 1,
                instruction(4, 23), 2, 1, 4,
                instruction(4, 23), 3, 1, 3,
                instruction(9, 25), 4, 1, 1, 0, 0, 0, 1, 0,
                instruction(3, 1), 4, 5,
                instruction(3, 1), 3, 6,
                instruction(5, 95), 2, 7, 5, 6);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }



    @Test
    void acceptsImageGatherWithMatchingSampledImageTypes() {
        ByteBuffer code = module(16,
                instruction(3, 22), 1, 32,
                instruction(4, 23), 2, 1, 4,
                instruction(4, 23), 3, 1, 2,
                instruction(9, 25), 4, 1, 1, 0, 0, 0, 1, 0,
                instruction(2, 26), 5,
                instruction(3, 27), 6, 4,
                instruction(3, 1), 4, 7,
                instruction(4, 21), 8, 32, 0,
                instruction(3, 1), 5, 12,
                instruction(5, 86), 6, 9, 7, 12,
                instruction(3, 1), 3, 11,
                instruction(3, 1), 8, 13,
                instruction(6, 96), 2, 10, 9, 11, 13);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageGatherConstOffsetsArrayWithWrongLength() {
        ByteBuffer code = module(26,
                instruction(2, 17), 25,
                instruction(3, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(4, 23), 3, 2, 4,
                instruction(4, 23), 4, 2, 2,
                instruction(9, 25), 5, 1, 1, 0, 0, 0, 1, 0,
                instruction(2, 26), 6,
                instruction(3, 27), 7, 5,
                instruction(3, 1), 5, 8,
                instruction(3, 21), 9, 32, 0,
                instruction(5, 86), 7, 10, 8, 6,
                instruction(3, 1), 4, 11,
                instruction(3, 1), 9, 12,
                instruction(4, 21), 14, 32, 0,
                instruction(4, 43), 14, 15, 3,
                instruction(4, 23), 16, 14, 2,
                instruction(4, 43), 14, 17, 0,
                instruction(4, 43), 14, 18, 1,
                instruction(5, 44), 16, 19, 17, 18,
                instruction(4, 28), 20, 16, 15,
                instruction(7, 44), 20, 21, 19, 19, 19, 19,
                instruction(8, 96), 3, 22, 10, 11, 12, 0x20, 21);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsImageGatherConstOffsetsWithFourConstantVec2Elements() {
        ByteBuffer code = module(26,
                instruction(2, 17), 25,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(4, 23), 3, 2, 4,
                instruction(4, 23), 4, 2, 2,
                instruction(9, 25), 5, 2, 1, 0, 0, 0, 1, 0,
                instruction(2, 26), 6,
                instruction(3, 27), 7, 5,
                instruction(3, 1), 5, 8,
                instruction(3, 1), 6, 13,
                instruction(4, 21), 9, 32, 0,
                instruction(5, 86), 7, 10, 8, 13,
                instruction(3, 1), 4, 11,
                instruction(3, 1), 9, 12,
                instruction(4, 21), 14, 32, 0,
                instruction(4, 43), 14, 15, 4,
                instruction(4, 23), 16, 14, 2,
                instruction(4, 43), 14, 17, 0,
                instruction(4, 43), 14, 18, 1,
                instruction(5, 44), 16, 19, 17, 18,
                instruction(4, 28), 20, 16, 15,
                instruction(7, 44), 20, 21, 19, 19, 19, 19,
                instruction(8, 96), 3, 22, 10, 11, 12, 0x20, 21);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageGatherConstOffsetsWithoutImageGatherExtendedCapability() {
        ByteBuffer code = module(25,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(4, 23), 3, 2, 4,
                instruction(4, 23), 4, 2, 2,
                instruction(9, 25), 5, 2, 1, 0, 0, 0, 1, 0,
                instruction(2, 26), 6,
                instruction(3, 27), 7, 5,
                instruction(3, 1), 5, 8,
                instruction(3, 1), 6, 13,
                instruction(4, 21), 9, 32, 0,
                instruction(5, 86), 7, 10, 8, 13,
                instruction(3, 1), 4, 11,
                instruction(3, 1), 9, 12,
                instruction(4, 21), 14, 32, 0,
                instruction(4, 43), 14, 15, 4,
                instruction(4, 23), 16, 14, 2,
                instruction(4, 43), 14, 17, 0,
                instruction(4, 43), 14, 18, 1,
                instruction(5, 44), 16, 19, 17, 18,
                instruction(4, 28), 20, 16, 15,
                instruction(7, 44), 20, 21, 19, 19, 19, 19,
                instruction(8, 96), 3, 22, 10, 11, 12, 0x20, 21);

        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsImageGatherConstOffsetsWithNullArrayConstant() {
        ByteBuffer code = module(26,
                instruction(2, 17), 25,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(4, 23), 3, 2, 4,
                instruction(4, 23), 4, 2, 2,
                instruction(9, 25), 5, 2, 1, 0, 0, 0, 1, 0,
                instruction(2, 26), 6,
                instruction(3, 27), 7, 5,
                instruction(3, 1), 5, 8,
                instruction(3, 1), 6, 13,
                instruction(4, 21), 9, 32, 0,
                instruction(5, 86), 7, 10, 8, 13,
                instruction(3, 1), 4, 11,
                instruction(3, 1), 9, 12,
                instruction(4, 21), 14, 32, 0,
                instruction(4, 43), 14, 15, 4,
                instruction(4, 23), 16, 14, 2,
                instruction(4, 43), 14, 17, 0,
                instruction(4, 43), 14, 18, 1,
                instruction(5, 44), 16, 19, 17, 18,
                instruction(4, 28), 20, 16, 15,
                instruction(3, 46), 20, 21,
                instruction(8, 96), 3, 22, 10, 11, 12, 0x20, 21);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageGatherConstOffsetsWithNonVectorArrayConstituent() {
        ByteBuffer code = module(26,
                instruction(2, 17), 25,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(4, 23), 3, 2, 4,
                instruction(4, 23), 4, 2, 2,
                instruction(9, 25), 5, 2, 1, 0, 0, 0, 1, 0,
                instruction(2, 26), 6,
                instruction(3, 27), 7, 5,
                instruction(3, 1), 5, 8,
                instruction(3, 1), 6, 13,
                instruction(4, 21), 9, 32, 0,
                instruction(5, 86), 7, 10, 8, 13,
                instruction(3, 1), 4, 11,
                instruction(3, 1), 9, 12,
                instruction(4, 21), 14, 32, 0,
                instruction(4, 43), 14, 15, 4,
                instruction(4, 23), 16, 14, 2,
                instruction(4, 43), 14, 17, 0,
                instruction(4, 43), 14, 18, 1,
                instruction(5, 44), 16, 19, 17, 18,
                instruction(4, 28), 20, 16, 15,
                instruction(7, 44), 20, 21, 19, 19, 19, 17,
                instruction(8, 96), 3, 22, 10, 11, 12, 0x20, 21);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImageGatherWithWrongCoordinateComponentType() {
        ByteBuffer code = module(16,
                instruction(4, 21), 1, 32, 0,
                instruction(4, 23), 2, 1, 4,
                instruction(4, 23), 3, 1, 2,
                instruction(9, 25), 4, 1, 1, 0, 0, 0, 1, 0,
                instruction(2, 26), 5,
                instruction(3, 27), 6, 4,
                instruction(3, 1), 4, 7,
                instruction(3, 21), 8, 32, 0,
                instruction(5, 86), 6, 9, 7, 5,
                instruction(4, 23), 11, 8, 2,
                instruction(3, 1), 11, 12,
                instruction(6, 96), 2, 10, 9, 12, 8);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsImageDrefGatherWithDepthImage() {
        ByteBuffer code = module(14,
                instruction(3, 22), 1, 32,
                instruction(4, 23), 2, 1, 4,
                instruction(4, 23), 3, 1, 2,
                instruction(9, 25), 4, 1, 1, 1, 0, 0, 1, 0,
                instruction(2, 26), 5,
                instruction(3, 27), 6, 4,
                instruction(3, 1), 4, 7,
                instruction(3, 1), 5, 12,
                instruction(5, 86), 6, 8, 7, 12,
                instruction(3, 1), 3, 10,
                instruction(3, 1), 1, 11,
                instruction(6, 97), 2, 9, 8, 10, 11);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }


    @Test
    void acceptsImplicitLodImageSampleWithTrailingCoordinateComponents() {
        ByteBuffer code = module(14,
                instruction(3, 22), 1, 32,
                instruction(4, 23), 2, 1, 4,
                instruction(4, 23), 3, 1, 2,
                instruction(4, 23), 4, 1, 3,
                instruction(9, 25), 5, 1, 1, 0, 0, 0, 1, 0,
                instruction(2, 26), 6,
                instruction(3, 27), 7, 5,
                instruction(3, 1), 5, 8,
                instruction(3, 1), 6, 9,
                instruction(5, 86), 7, 10, 8, 9,
                instruction(3, 1), 4, 11,
                instruction(5, 87), 2, 12, 10, 11);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }


    @Test
    void rejectsImageSampleBiasWithoutRequiredShaderCapability() {
        ByteBuffer code = module(14,
                instruction(3, 22), 1, 32,
                instruction(4, 23), 2, 1, 4,
                instruction(4, 23), 3, 1, 2,
                instruction(9, 25), 4, 1, 1, 0, 0, 0, 1, 0,
                instruction(2, 26), 5,
                instruction(3, 27), 6, 4,
                instruction(3, 1), 4, 7,
                instruction(3, 1), 5, 8,
                instruction(5, 86), 6, 9, 7, 8,
                instruction(3, 1), 3, 10,
                instruction(3, 1), 1, 11,
                instruction(4, 43), 1, 12, 0,
                instruction(7, 87), 2, 13, 9, 10, 1, 12);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsExplicitLodImageSampleWithLodOperand() {
        ByteBuffer code = module(15,
                instruction(3, 22), 1, 32,
                instruction(4, 23), 2, 1, 4,
                instruction(4, 23), 3, 1, 2,
                instruction(9, 25), 4, 1, 1, 0, 0, 0, 1, 0,
                instruction(2, 26), 5,
                instruction(3, 27), 6, 4,
                instruction(3, 1), 4, 7,
                instruction(3, 1), 5, 8,
                instruction(5, 86), 6, 9, 7, 8,
                instruction(3, 1), 3, 10,
                instruction(3, 1), 1, 11,
                instruction(7, 88), 2, 12, 9, 10, 2, 11);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsExplicitLodImageSampleWithGradOperands() {
        ByteBuffer code = module(12,
                instruction(3, 22), 1, 32,
                instruction(4, 23), 2, 1, 4,
                instruction(4, 23), 3, 1, 2,
                instruction(9, 25), 4, 1, 1, 0, 0, 0, 1, 0,
                instruction(2, 26), 5,
                instruction(3, 27), 6, 4,
                instruction(3, 1), 4, 7,
                instruction(3, 1), 5, 8,
                instruction(5, 86), 6, 9, 7, 8,
                instruction(3, 1), 3, 10,
                instruction(8, 88), 2, 11, 9, 10, 4, 10, 10);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsExplicitLodImageSampleWithBothLodAndGrad() {
        ByteBuffer code = module(16,
                instruction(3, 22), 1, 32,
                instruction(4, 23), 2, 1, 4,
                instruction(4, 23), 3, 1, 2,
                instruction(9, 25), 4, 1, 1, 0, 0, 0, 1, 0,
                instruction(2, 26), 5,
                instruction(3, 27), 6, 4,
                instruction(3, 1), 4, 7,
                instruction(3, 1), 5, 8,
                instruction(5, 86), 6, 9, 7, 8,
                instruction(3, 1), 3, 10,
                instruction(3, 1), 1, 11,
                instruction(3, 1), 1, 12,
                instruction(8, 88), 2, 13, 9, 10, 6, 11, 12);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImplicitLodImageSampleWithNoneImageOperandsMask() {
        ByteBuffer code = module(14,
                instruction(3, 22), 1, 32,
                instruction(4, 23), 2, 1, 4,
                instruction(4, 23), 3, 1, 2,
                instruction(9, 25), 4, 1, 1, 0, 0, 0, 1, 0,
                instruction(2, 26), 5,
                instruction(3, 27), 6, 4,
                instruction(3, 1), 4, 7,
                instruction(3, 1), 5, 8,
                instruction(5, 86), 6, 9, 7, 8,
                instruction(3, 1), 3, 10,
                instruction(3, 1), 1, 11,
                instruction(6, 87), 2, 12, 9, 10, 0, 11);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsImplicitLodImageSampleWithLodOperand() {
        ByteBuffer code = module(14,
                instruction(3, 22), 1, 32,
                instruction(4, 23), 2, 1, 4,
                instruction(4, 23), 3, 1, 2,
                instruction(9, 25), 4, 1, 1, 0, 0, 0, 1, 0,
                instruction(2, 26), 5,
                instruction(3, 27), 6, 4,
                instruction(3, 1), 4, 7,
                instruction(3, 1), 5, 8,
                instruction(5, 86), 6, 9, 7, 8,
                instruction(3, 1), 3, 10,
                instruction(3, 1), 1, 11,
                instruction(6, 87), 2, 12, 9, 10, 2, 11);
        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsDepthReferenceSampleWithScalarFloatResult() {
        ByteBuffer code = module(14,
                instruction(3, 22), 1, 32,
                instruction(4, 23), 2, 1, 4,
                instruction(4, 23), 3, 1, 2,
                instruction(9, 25), 4, 1, 1, 1, 0, 0, 1, 0,
                instruction(2, 26), 5,
                instruction(3, 27), 6, 4,
                instruction(3, 1), 4, 7,
                instruction(3, 1), 5, 8,
                instruction(5, 86), 6, 9, 7, 8,
                instruction(3, 1), 3, 10,
                instruction(3, 1), 1, 11,
                instruction(3, 1), 1, 12,
                instruction(6, 89), 1, 13, 9, 10, 12);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }
 
    @Test
    void validatesIntegerImageFormatSampledTypeWidths() {
        ByteBuffer valid32 = module(5,
                instruction(4, 21), 1, 32, 1,
                instruction(9, 25), 2, 1, 1, 0, 0, 0, 2, 24);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(valid32));

        ByteBuffer invalid64For32BitFormat = module(5,
                instruction(4, 21), 1, 64, 1,
                instruction(9, 25), 2, 1, 1, 0, 0, 0, 2, 24);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(invalid64For32BitFormat));

        ByteBuffer valid64 = module(5,
                instruction(2, 17), 5016,
                instruction(4, 21), 1, 64, 1,
                instruction(9, 25), 2, 1, 1, 0, 0, 0, 2, 41);
        assertDoesNotThrow(() -> SpirvIdReferences.validate(valid64));

        ByteBuffer invalid32For64BitFormat = module(5,
                instruction(2, 17), 5016,
                instruction(4, 21), 1, 32, 1,
                instruction(9, 25), 2, 1, 1, 0, 0, 0, 2, 41);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(invalid32For64BitFormat));

        ByteBuffer missingInt64ImageCapability = module(5,
                instruction(4, 21), 1, 64, 1,
                instruction(9, 25), 2, 1, 1, 0, 0, 0, 2, 0);
        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(missingInt64ImageCapability));
    }



    @Test
    void rejectsDynamicTexelAvailabilityScopeWithImplicitRayQueryPositionFetchCapability() {
        ByteBuffer code = moduleWithVersion(0x00010500, 10,
                instruction(2, 17), 5345,
                instruction(2, 17), 5391,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(4, 23), 9, 2, 4,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 9, 7,
                instruction(3, 1), 1, 8,
                instruction(6, 99), 5, 6, 7, 1280, 8);

        assertThrows(IllegalArgumentException.class,
                () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsShaderCallTexelAvailabilityScopeWithImplicitRayTracingCapability() {
        ByteBuffer code = moduleWithVersion(0x00010500, 10,
                instruction(2, 17), 5345,
                instruction(2, 17), 4478,
                instruction(3, 14), 0, 3,
                instruction(4, 21), 1, 32, 0,
                instruction(3, 22), 2, 32,
                instruction(9, 25), 3, 2, 1, 0, 0, 0, 2, 4,
                instruction(4, 23), 4, 1, 2,
                instruction(4, 23), 9, 2, 4,
                instruction(3, 1), 3, 5,
                instruction(3, 1), 4, 6,
                instruction(3, 1), 9, 7,
                instruction(4, 43), 1, 8, 6,
                instruction(6, 99), 5, 6, 7, 1280, 8);

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }
}
