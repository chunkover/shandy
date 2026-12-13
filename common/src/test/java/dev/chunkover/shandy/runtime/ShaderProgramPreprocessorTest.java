package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShaderProgramPreprocessorTest {
    private static ShaderResourceId id(String value) {
        return ShaderResourceId.parse(value);
    }

    @Test
    void preprocessesBothStagesAgainstTheSameResolver() {
        ShaderSourceMap source = ShaderSourceMap.builder()
                .shader(id("example:post/blur"), ShaderStage.VERTEX,
                        "#version 450\n#include \"example:common/math\"\nvoid main() {}")
                .shader(id("example:post/blur"), ShaderStage.FRAGMENT,
                        "#version 450\n#include \"example:common/math\"\nout vec4 color;")
                .include(id("example:common/math"), "const float VALUE = 1.0;")
                .build();

        var result = ShaderProgramPreprocessor.preprocess(id("example:post/blur"), source);

        assertTrue(result.successful());
        var program = result.program().orElseThrow();
        assertEquals(ShaderStage.VERTEX, program.vertex().stage());
        assertEquals(ShaderStage.FRAGMENT, program.fragment().stage());
        assertTrue(program.vertex().source().contains("const float VALUE = 1.0;"));
        assertTrue(program.fragment().source().contains("const float VALUE = 1.0;"));
        assertEquals(3, program.vertex().sourceMap().size());
        assertEquals(3, program.fragment().sourceMap().size());
    }

    @Test
    void reportsBothMissingStagesWithoutReturningPartialProgram() {
        var result = ShaderProgramPreprocessor.preprocess(
                id("example:missing"),
                ShaderSourceMap.builder().build()
        );

        assertFalse(result.successful());
        assertTrue(result.program().isEmpty());
        assertEquals(2, result.diagnostics().size());
        assertTrue(result.diagnostics().stream()
                .allMatch(diagnostic -> diagnostic.code()
                        == ShaderProgramPreprocessor.Code.MISSING_STAGE));
    }

    @Test
    void doesNotReturnPartialProgramWhenOnlyOneStageIsMissing() {
        ShaderSourceMap source = ShaderSourceMap.builder()
                .shader(id("example:incomplete"), ShaderStage.VERTEX, "void main() {}")
                .build();

        var result = ShaderProgramPreprocessor.preprocess(id("example:incomplete"), source);

        assertFalse(result.successful());
        assertTrue(result.program().isEmpty());
        assertEquals(1, result.diagnostics().size());
        var diagnostic = result.diagnostics().getFirst();
        assertEquals(ShaderProgramPreprocessor.Code.MISSING_STAGE, diagnostic.code());
        assertEquals(ShaderStage.FRAGMENT, diagnostic.stage());
        assertTrue(diagnostic.includeDiagnostic().isEmpty());
    }

    @Test
    void reportsIncludeFailureWithStageAndOriginalDiagnostic() {
        ShaderSourceMap source = ShaderSourceMap.builder()
                .shader(id("example:broken"), ShaderStage.VERTEX,
                        "#include \"example:missing\"")
                .shader(id("example:broken"), ShaderStage.FRAGMENT, "void main() {}")
                .build();

        var result = ShaderProgramPreprocessor.preprocess(id("example:broken"), source);

        assertFalse(result.successful());
        var diagnostic = result.diagnostics().getFirst();
        assertEquals(ShaderProgramPreprocessor.Code.INCLUDE_PREPROCESSING_FAILED, diagnostic.code());
        assertEquals(ShaderStage.VERTEX, diagnostic.stage());
        assertEquals(GlslIncludePreprocessor.Code.MISSING_INCLUDE,
                diagnostic.includeDiagnostic().orElseThrow().code());
    }

    @Test
    void keepsStageSourceMapsImmutable() {
        ShaderSourceMap source = ShaderSourceMap.builder()
                .shader(id("example:program"), ShaderStage.VERTEX, "void main() {}")
                .shader(id("example:program"), ShaderStage.FRAGMENT, "void main() {}")
                .build();

        var program = ShaderProgramPreprocessor.preprocess(id("example:program"), source)
                .program().orElseThrow();

        assertThrows(UnsupportedOperationException.class,
                () -> program.vertex().sourceMap().add(
                        new GlslIncludePreprocessor.SourceLocation(2, id("example:program"), 2)));
    }
}
