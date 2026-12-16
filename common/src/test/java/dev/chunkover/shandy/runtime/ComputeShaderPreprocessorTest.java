package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ComputeShaderPreprocessorTest {
    private static ShaderResourceId id(String value) {
        return ShaderResourceId.parse(value);
    }

    @Test
    void preprocessesComputeStageAndExpandsIncludes() {
        ShaderSourceMap source = ShaderSourceMap.builder()
                .shader(id("example:compute/particles"), ShaderStage.COMPUTE,
                        "#version 450\n#include \"example:common/math\"\nvoid main() {}")
                .include(id("example:common/math"), "const uint GROUP_SIZE = 64u;")
                .build();

        var result = ComputeShaderPreprocessor.preprocess(id("example:compute/particles"), source);

        assertTrue(result.successful());
        var stage = result.source().orElseThrow();
        assertEquals(ShaderStage.COMPUTE, stage.stage());
        assertTrue(stage.source().contains("const uint GROUP_SIZE = 64u;"));
        assertEquals(3, stage.sourceMap().size());
    }

    @Test
    void reportsMissingComputeStage() {
        var result = ComputeShaderPreprocessor.preprocess(
                id("example:compute/missing"), ShaderSourceMap.builder().build());

        assertFalse(result.successful());
        assertEquals(ShaderProgramPreprocessor.Code.MISSING_STAGE,
                result.diagnostics().getFirst().code());
    }

    @Test
    void reportsComputeIncludeFailures() {
        ShaderSourceMap source = ShaderSourceMap.builder()
                .shader(id("example:compute/broken"), ShaderStage.COMPUTE,
                        "#include \"example:common/missing\"")
                .build();

        var result = ComputeShaderPreprocessor.preprocess(id("example:compute/broken"), source);

        assertFalse(result.successful());
        var diagnostic = result.diagnostics().getFirst();
        assertEquals(ShaderProgramPreprocessor.Code.INCLUDE_PREPROCESSING_FAILED, diagnostic.code());
        assertEquals(GlslIncludePreprocessor.Code.MISSING_INCLUDE,
                diagnostic.includeDiagnostic().orElseThrow().code());
    }
}
