package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ComputePipelineDescriptor;
import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;
import dev.chunkover.shandy.api.ShaderBindingLayout;
import org.junit.jupiter.api.Test;

import java.util.List;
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
