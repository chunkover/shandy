package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShaderResourceCatalogTest {
    @Test
    void mapsProgramStagesAndIncludesToStableNamespacedIds() {
        var result = ShaderResourceCatalog.builder()
                .addShader("examplemod", "post/contrast.vsh", "vertex source")
                .addShader("examplemod", "post/contrast.fsh", "fragment source")
                .addShader("examplemod", "compute/particles.csh", "compute source")
                .addInclude("examplemod", "common/color.glsl", "include source")
                .build();

        assertEquals(3, result.shaderCount());
        assertEquals(1, result.includeCount());
        assertEquals("vertex source", result.sources()
                .find(ShaderResourceId.parse("examplemod:post/contrast"), ShaderStage.VERTEX)
                .orElseThrow());
        assertEquals("fragment source", result.sources()
                .find(ShaderResourceId.parse("examplemod:post/contrast"), ShaderStage.FRAGMENT)
                .orElseThrow());
        assertEquals("compute source", result.sources()
                .find(ShaderResourceId.parse("examplemod:compute/particles"), ShaderStage.COMPUTE)
                .orElseThrow());
        assertEquals("include source", result.sources()
                .findInclude(ShaderResourceId.parse("examplemod:common/color"))
                .orElseThrow());
    }

    @Test
    void rejectsUnsupportedAssetExtensions() {
        var shaders = ShaderResourceCatalog.builder();
        assertThrows(IllegalArgumentException.class,
                () -> shaders.addShader("examplemod", "post/contrast.glsl", "source"));

        var includes = ShaderResourceCatalog.builder();
        assertThrows(IllegalArgumentException.class,
                () -> includes.addInclude("examplemod", "common/color.fsh", "source"));
    }

    @Test
    void rejectsDuplicateStageAndIncludeEntries() {
        var shaders = ShaderResourceCatalog.builder()
                .addShader("examplemod", "post/contrast.vsh", "first");
        assertThrows(IllegalArgumentException.class,
                () -> shaders.addShader("examplemod", "post/contrast.vsh", "second"));

        var includes = ShaderResourceCatalog.builder()
                .addInclude("examplemod", "common/color.glsl", "first");
        assertThrows(IllegalArgumentException.class,
                () -> includes.addInclude("examplemod", "common/color.glsl", "second"));
    }

    @Test
    void rejectsInvalidNamespacesAndTraversalPaths() {
        var invalidNamespace = ShaderResourceCatalog.builder();
        assertThrows(IllegalArgumentException.class,
                () -> invalidNamespace.addShader("ExampleMod", "post/contrast.vsh", "source"));

        var traversal = ShaderResourceCatalog.builder();
        assertThrows(IllegalArgumentException.class,
                () -> traversal.addInclude("examplemod", "../shared/color.glsl", "source"));

        var absolutePath = ShaderResourceCatalog.builder();
        assertThrows(IllegalArgumentException.class,
                () -> absolutePath.addShader("examplemod", "/post/contrast.fsh", "source"));
    }

    @Test
    void rejectsBlankShaderAndIncludeSources() {
        var shader = ShaderResourceCatalog.builder();
        assertThrows(IllegalArgumentException.class,
                () -> shader.addShader("examplemod", "post/contrast.vsh", "  \n"));

        var include = ShaderResourceCatalog.builder();
        assertThrows(IllegalArgumentException.class,
                () -> include.addInclude("examplemod", "common/color.glsl", ""));
    }

    @Test
    void builderCannotBeReusedAfterBuild() {
        var builder = ShaderResourceCatalog.builder();
        builder.addShader("examplemod", "post/contrast.vsh", "source");
        builder.build();

        assertThrows(IllegalStateException.class,
                () -> builder.addShader("examplemod", "post/contrast.fsh", "source"));
        assertThrows(IllegalStateException.class, builder::build);
    }
}
