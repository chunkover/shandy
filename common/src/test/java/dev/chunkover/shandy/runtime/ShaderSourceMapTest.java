package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShaderSourceMapTest {
    private static final ShaderResourceId FULLSCREEN =
            new ShaderResourceId("shandy", "post/fullscreen");
    private static final ShaderResourceId COMMON =
            new ShaderResourceId("shandy", "include/common");

    @Test
    void resolvesVertexFragmentAndIncludeSources() {
        ShaderSourceMap source = ShaderSourceMap.builder()
                .shader(FULLSCREEN, ShaderStage.VERTEX, "void main() { gl_Position = vec4(0.0); }")
                .shader(FULLSCREEN, ShaderStage.FRAGMENT, "void main() { }")
                .include(COMMON, "vec3 shandyIdentity(vec3 value) { return value; }")
                .build();

        assertTrue(source.find(FULLSCREEN, ShaderStage.VERTEX).orElseThrow().contains("gl_Position"));
        assertTrue(source.find(FULLSCREEN, ShaderStage.FRAGMENT).orElseThrow().contains("void main"));
        assertTrue(source.findInclude(COMMON).orElseThrow().contains("shandyIdentity"));
        assertEquals(2, source.shaderCount());
        assertEquals(1, source.includeCount());
    }

    @Test
    void returnsEmptyForMissingResources() {
        ShaderSourceMap source = ShaderSourceMap.builder().build();

        assertTrue(source.find(FULLSCREEN, ShaderStage.VERTEX).isEmpty());
        assertTrue(source.findInclude(COMMON).isEmpty());
    }

    @Test
    void rejectsDuplicateEntriesAndBlankSource() {
        assertThrows(IllegalArgumentException.class, () -> ShaderSourceMap.builder()
                .shader(FULLSCREEN, ShaderStage.VERTEX, "first")
                .shader(FULLSCREEN, ShaderStage.VERTEX, "second"));
        assertThrows(IllegalArgumentException.class, () -> ShaderSourceMap.builder()
                .include(COMMON, "first")
                .include(COMMON, "second"));
        assertThrows(IllegalArgumentException.class, () -> ShaderSourceMap.builder()
                .shader(FULLSCREEN, ShaderStage.FRAGMENT, "  "));
    }

    @Test
    void builderCannotBeReusedAfterBuild() {
        ShaderSourceMap.Builder builder = ShaderSourceMap.builder();
        builder.build();

        assertThrows(IllegalStateException.class, () -> builder.shader(
                FULLSCREEN, ShaderStage.VERTEX, "void main() {}"));
        assertThrows(IllegalStateException.class, builder::build);
    }

    @Test
    void snapshotsAreIndependentFromBuilderAfterBuild() {
        ShaderSourceMap.Builder builder = ShaderSourceMap.builder()
                .shader(FULLSCREEN, ShaderStage.VERTEX, "old source");
        ShaderSourceMap snapshot = builder.build();

        assertEquals("old source", snapshot.find(FULLSCREEN, ShaderStage.VERTEX).orElseThrow());
    }
}
