package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ComputePipelineDescriptor;
import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;
import dev.chunkover.shandy.api.ShaderBindingLayout;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ComputeShaderValidatorTest {
    private static final ComputePipelineDescriptor DESCRIPTOR = new ComputePipelineDescriptor(
            ShaderResourceId.parse("example:compute/particles"),
            ShaderBindingLayout.empty(),
            new ComputePipelineDescriptor.WorkgroupSize(8, 4, 2));

    private static ShaderProgramPreprocessor.StageSource source(String text) {
        return new ShaderProgramPreprocessor.StageSource(ShaderStage.COMPUTE, text, List.of());
    }

    @Test
    void validatesMatchingExplicitLocalSize() {
        var result = ComputeShaderValidator.validate(source(
                "#version 450\nlayout(local_size_x = 8, local_size_y=4, local_size_z = 2) in;\nvoid main() {}"),
                DESCRIPTOR);
        assertTrue(result.successful());
        assertEquals(new ComputeShaderValidator.WorkgroupSize(8, 4, 2),
                result.workgroupSize().orElseThrow());
    }

    @Test
    void ignoresCommentsAndPreservesLayoutInsideStrings() {
        var result = ComputeShaderValidator.validate(source(
                "/* layout(local_size_x=1, local_size_y=1, local_size_z=1) in; */\n"
                        + "const char* text = \"layout(local_size_x=1) in;\";\n"
                        + "// layout(local_size_x=2, local_size_y=2, local_size_z=2) in;\n"
                        + "layout(local_size_x=8, local_size_y=4, local_size_z=2) in;"),
                DESCRIPTOR);
        assertTrue(result.successful());
    }

    @Test
    void rejectsMissingOrIncompleteLayout() {
        assertCode("", ComputeShaderValidator.Code.MISSING_LOCAL_SIZE);
        assertCode("layout(local_size_x=8, local_size_y=4) in;",
                ComputeShaderValidator.Code.MISSING_DIMENSION);
    }

    @Test
    void rejectsMismatchedDuplicateAndNonLiteralDimensions() {
        assertCode("layout(local_size_x=8, local_size_y=4, local_size_z=1) in;",
                ComputeShaderValidator.Code.WORKGROUP_SIZE_MISMATCH);
        assertCode("layout(local_size_x=8, local_size_x=8, local_size_y=4, local_size_z=2) in;",
                ComputeShaderValidator.Code.DUPLICATE_DIMENSION);
        assertCode("layout(local_size_x=SIZE, local_size_y=4, local_size_z=2) in;",
                ComputeShaderValidator.Code.NON_LITERAL_DIMENSION);
    }


    @Test
    void resolvesObjectLikeMacrosAndCheckedIntegerExpressions() {
        var result = ComputeShaderValidator.validate(source(
                "#define BASE 2\n"
                        + "#define LOCAL_X (BASE * 4)\n"
                        + "#define LOCAL_Y (0x2u + BASE)\n"
                        + "#define LOCAL_Z BASE\n"
                        + "layout(local_size_x=LOCAL_X, local_size_y=LOCAL_Y, local_size_z=LOCAL_Z) in;"),
                DESCRIPTOR);
        assertTrue(result.successful(), () -> result.diagnostic().toString());
        assertEquals(new ComputeShaderValidator.WorkgroupSize(8, 4, 2),
                result.workgroupSize().orElseThrow());
    }


    @Test
    void parsesParenthesizedExpressionsInsideTheLayoutDeclaration() {
        var result = ComputeShaderValidator.validate(source(
                "#define BASE 2\n"
                        + "layout(local_size_x=((BASE * 4)), local_size_y=(BASE + 2), local_size_z=BASE) in;"),
                DESCRIPTOR);
        assertTrue(result.successful(), () -> result.diagnostic().toString());
    }

    @Test
    void onlyUsesMacrosDefinedBeforeTheLayout() {
        assertCode("layout(local_size_x=SIZE, local_size_y=4, local_size_z=2) in;\n"
                        + "#define SIZE 8",
                ComputeShaderValidator.Code.NON_LITERAL_DIMENSION);
    }

    @Test
    void emptyObjectLikeRedefinitionDoesNotRetainThePreviousValue() {
        assertCode("#define SIZE 8\\n#define SIZE\\n"
                        + "layout(local_size_x=SIZE, local_size_y=4, local_size_z=2) in;",
                ComputeShaderValidator.Code.NON_LITERAL_DIMENSION);
    }

    @Test
    void rejectsRecursiveFunctionLikeAndOverflowingMacros() {
        assertCode("#define SIZE OTHER\n#define OTHER SIZE\n"
                        + "layout(local_size_x=SIZE, local_size_y=4, local_size_z=2) in;",
                ComputeShaderValidator.Code.NON_LITERAL_DIMENSION);
        assertCode("#define SIZE(x) (x)\n"
                        + "layout(local_size_x=SIZE, local_size_y=4, local_size_z=2) in;",
                ComputeShaderValidator.Code.NON_LITERAL_DIMENSION);
        assertCode("#define SIZE (9223372036854775807 * 2)\n"
                        + "layout(local_size_x=SIZE, local_size_y=4, local_size_z=2) in;",
                ComputeShaderValidator.Code.NON_LITERAL_DIMENSION);
    }



    @Test
    void evaluatesBitwiseAndShiftExpressionsWithGlSlPrecedence() {
        var result = ComputeShaderValidator.validate(source(
                "#define BASE 1\n"
                        + "#define LOCAL_X (BASE << 3)\n"
                        + "#define LOCAL_Y ((1 << 2) | 0)\n"
                        + "#define LOCAL_Z ((~0u & 6) ^ 4)\n"
                        + "layout(local_size_x=LOCAL_X, local_size_y=LOCAL_Y, local_size_z=LOCAL_Z) in;"),
                DESCRIPTOR);
        assertTrue(result.successful(), () -> result.diagnostic().toString());
    }


    @Test
    void rejectsShiftCountsOutsideTheGlslIntegerWidth() {
        assertCode("#define SIZE (1 << 32)\n"
                        + "layout(local_size_x=SIZE, local_size_y=4, local_size_z=2) in;",
                ComputeShaderValidator.Code.NON_LITERAL_DIMENSION);
        assertCode("#define SIZE (8 >> 32)\n"
                        + "layout(local_size_x=SIZE, local_size_y=4, local_size_z=2) in;",
                ComputeShaderValidator.Code.NON_LITERAL_DIMENSION);
    }

    @Test
    void joinsContinuedObjectLikeMacroDefinitions() {
        var result = ComputeShaderValidator.validate(source(
                "#define BASE 2\n"
                        + "#define LOCAL_X (BASE * \\\n"
                        + "    4)\n"
                        + "#define LOCAL_Y (BASE << 1)\n"
                        + "#define LOCAL_Z BASE\n"
                        + "layout(local_size_x=LOCAL_X, local_size_y=LOCAL_Y, local_size_z=LOCAL_Z) in;"),
                DESCRIPTOR);
        assertTrue(result.successful(), () -> result.diagnostic().toString());
    }

    @Test
    void rejectsLogicalOperatorsUntilTheirPrecedenceIsModeled() {
        assertCode("#define SIZE (1 && 8)\n"
                        + "layout(local_size_x=SIZE, local_size_y=4, local_size_z=2) in;",
                ComputeShaderValidator.Code.NON_LITERAL_DIMENSION);
        assertCode("#define SIZE (1 || 8)\n"
                        + "layout(local_size_x=SIZE, local_size_y=4, local_size_z=2) in;",
                ComputeShaderValidator.Code.NON_LITERAL_DIMENSION);
    }

    @Test
    void rejectsMacrosChangedInsideConditionalPreprocessorBranches() {
        assertCode("#if FEATURE_ENABLED\n#define SIZE 8\n#endif\n"
                        + "layout(local_size_x=SIZE, local_size_y=4, local_size_z=2) in;",
                ComputeShaderValidator.Code.NON_LITERAL_DIMENSION);
        assertCode("#define SIZE 8\n#if FEATURE_ENABLED\n#undef SIZE\n#endif\n"
                        + "layout(local_size_x=SIZE, local_size_y=4, local_size_z=2) in;",
                ComputeShaderValidator.Code.NON_LITERAL_DIMENSION);
    }

    @Test
    void rejectsZeroAndOutOfRangeResolvedDimensions() {
        assertCode("#define SIZE (4 - 4)\n"
                        + "layout(local_size_x=SIZE, local_size_y=4, local_size_z=2) in;",
                ComputeShaderValidator.Code.INVALID_DIMENSION);
        assertCode("#define SIZE 2147483648\n"
                        + "layout(local_size_x=SIZE, local_size_y=4, local_size_z=2) in;",
                ComputeShaderValidator.Code.INVALID_DIMENSION);
    }

    @Test
    void rejectsMultipleLayoutsAndWrongShaderStage() {
        assertCode("layout(local_size_x=8, local_size_y=4, local_size_z=2) in;\n"
                        + "layout(local_size_x=8, local_size_y=4, local_size_z=2) in;",
                ComputeShaderValidator.Code.MULTIPLE_LOCAL_SIZE_LAYOUTS);
        var vertex = new ShaderProgramPreprocessor.StageSource(ShaderStage.VERTEX, "void main() {}", List.of());
        var result = ComputeShaderValidator.validate(vertex, DESCRIPTOR);
        assertEquals(ComputeShaderValidator.Code.WRONG_SHADER_STAGE,
                result.diagnostic().orElseThrow().code());
    }

    private static void assertCode(String shader, ComputeShaderValidator.Code expected) {
        var result = ComputeShaderValidator.validate(source(shader), DESCRIPTOR);
        assertFalse(result.successful());
        assertEquals(expected, result.diagnostic().orElseThrow().code());
    }
}
