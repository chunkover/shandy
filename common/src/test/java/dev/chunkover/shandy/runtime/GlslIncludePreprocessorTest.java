package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GlslIncludePreprocessorTest {
    private static ShaderResourceId id(String value) {
        return ShaderResourceId.parse(value);
    }

    @Test
    void expandsNestedIncludesAndTracksOriginalSourceLines() {
        ShaderSourceMap sources = ShaderSourceMap.builder()
                .include(id("example:common/math"), "float square(float x) { return x * x; }")
                .include(id("example:common/color"), "#include \"example:common/math\"\nvec3 tint(vec3 c) { return c; }")
                .build();

        var result = GlslIncludePreprocessor.preprocess(
                id("example:post/test"),
                "#version 150\n#include \"example:common/color\"\nvoid main() {}",
                sources
        );

        assertTrue(result.successful(), () -> result.diagnostics().toString());
        assertEquals(
                "#version 150\nfloat square(float x) { return x * x; }\nvec3 tint(vec3 c) { return c; }\nvoid main() {}",
                result.source().orElseThrow()
        );
        assertEquals(id("example:common/math"), result.sourceMap().get(1).sourceId());
        assertEquals(1, result.sourceMap().get(1).sourceLine());
        assertEquals(id("example:post/test"), result.sourceMap().get(3).sourceId());
        assertEquals(3, result.sourceMap().get(3).sourceLine());
    }

    @Test
    void leavesSourceUnchangedWhenThereAreNoIncludes() {
        String shader = "#version 150\nvoid main() {}";
        var result = GlslIncludePreprocessor.preprocess(id("example:post/test"), shader, ShaderSourceMap.builder().build());

        assertTrue(result.successful());
        assertEquals(shader, result.source().orElseThrow());
    }

    @Test
    void reportsMissingIncludeWithSourceLocation() {
        var result = GlslIncludePreprocessor.preprocess(
                id("example:post/test"), "#include \"example:missing/file\"",
                ShaderSourceMap.builder().build()
        );

        assertFalse(result.successful());
        assertEquals(GlslIncludePreprocessor.Code.MISSING_INCLUDE, result.diagnostics().getFirst().code());
        assertEquals(id("example:post/test"), result.diagnostics().getFirst().sourceId());
        assertEquals(1, result.diagnostics().getFirst().line());
    }

    @Test
    void detectsIncludeCycles() {
        ShaderSourceMap sources = ShaderSourceMap.builder()
                .include(id("example:a"), "#include \"example:b\"")
                .include(id("example:b"), "#include \"example:a\"")
                .build();

        var result = GlslIncludePreprocessor.preprocess(
                id("example:root"), "#include \"example:a\"", sources
        );

        assertFalse(result.successful());
        assertEquals(GlslIncludePreprocessor.Code.INCLUDE_CYCLE, result.diagnostics().getFirst().code());
        assertTrue(result.diagnostics().getFirst().message().contains("example:a -> example:b -> example:a"));
    }

    @Test
    void reportsMalformedAndInvalidIdentifiers() {
        var malformed = GlslIncludePreprocessor.preprocess(
                id("example:root"), "#include missing", ShaderSourceMap.builder().build()
        );
        var invalid = GlslIncludePreprocessor.preprocess(
                id("example:root"), "#include \"../escape\"", ShaderSourceMap.builder().build()
        );

        assertEquals(GlslIncludePreprocessor.Code.MALFORMED_DIRECTIVE, malformed.diagnostics().getFirst().code());
        assertEquals(GlslIncludePreprocessor.Code.INVALID_RESOURCE_ID, invalid.diagnostics().getFirst().code());
    }

    @Test
    void usesOneCapturedSourceResolverForTheWholeExpansion() {
        ShaderSourceRepository repository = new ShaderSourceRepository();
        repository.publish(ShaderSourceMap.builder().include(id("example:part"), "const float VALUE = 1.0;").build());
        ShaderSourceRepository.Snapshot captured = repository.snapshot();
        repository.publish(ShaderSourceMap.builder().include(id("example:part"), "const float VALUE = 2.0;").build());

        var result = GlslIncludePreprocessor.preprocess(
                id("example:root"), "#include \"example:part\"", captured
        );

        assertEquals("const float VALUE = 1.0;", result.source().orElseThrow());
    }
}
