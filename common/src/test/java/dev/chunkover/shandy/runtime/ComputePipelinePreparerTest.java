package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ComputePipelineDescriptor;
import dev.chunkover.shandy.api.ShaderBindingLayout;
import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ComputePipelinePreparerTest {
    private static ComputePipelineDescriptor descriptor() {
        return new ComputePipelineDescriptor(ShaderResourceId.parse("example:compute/main"),
                ShaderBindingLayout.empty(),
                new ComputePipelineDescriptor.WorkgroupSize(8, 4, 2));
    }

    @Test
    void preprocessesAndValidatesBeforeBackendCompilation() {
        var sources = ShaderSourceMap.builder()
                .shader(ShaderResourceId.parse("example:compute/main"), ShaderStage.COMPUTE,
                        "#version 450\n#include \"example:compute/size\"\nvoid main() {}")
                .include(ShaderResourceId.parse("example:compute/size"),
                        "layout(local_size_x=8, local_size_y=4, local_size_z=2) in;")
                .build();

        var result = ComputePipelinePreparer.prepare(descriptor(), sources);
        assertTrue(result.successful());
        assertTrue(result.source().orElseThrow().source().contains("local_size_z=2"));
    }

    @Test
    void stopsBeforeCompilationWhenWorkgroupDeclarationDoesNotMatch() {
        var sources = ShaderSourceMap.builder()
                .shader(ShaderResourceId.parse("example:compute/main"), ShaderStage.COMPUTE,
                        "layout(local_size_x=8, local_size_y=4, local_size_z=1) in;")
                .build();

        var result = ComputePipelinePreparer.prepare(descriptor(), sources);
        assertFalse(result.successful());
        assertEquals(ComputeShaderValidator.Code.WORKGROUP_SIZE_MISMATCH,
                result.validationDiagnostic().orElseThrow().code());
    }

    @Test
    void preservesPreprocessingDiagnostics() {
        var result = ComputePipelinePreparer.prepare(descriptor(), ShaderSourceMap.builder().build());
        assertFalse(result.successful());
        assertEquals(ShaderProgramPreprocessor.Code.MISSING_STAGE,
                result.preprocessingDiagnostics().getFirst().code());
        assertTrue(result.validationDiagnostic().isEmpty());
    }
}
