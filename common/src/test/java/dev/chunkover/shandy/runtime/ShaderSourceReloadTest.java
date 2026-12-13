package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ShaderSourceReloadTest {
    private static ShaderSourceReload.Asset asset(String namespace, String path, String source) {
        return new ShaderSourceReload.Asset(namespace, path, () -> source);
    }

    @Test
    void publishesOneCompleteGenerationAfterAllAssetsAreRead() {
        ShaderSourceRepository repository = new ShaderSourceRepository();

        var published = ShaderSourceReload.publish(
                repository,
                List.of(
                        asset("examplemod", "post/contrast.vsh", "vertex"),
                        asset("examplemod", "post/contrast.fsh", "fragment")
                ),
                List.of(asset("examplemod", "common/color.glsl", "include"))
        );

        assertEquals(1L, published.snapshot().generation());
        assertEquals(2, published.shaderCount());
        assertEquals(1, published.includeCount());
        assertSame(published.snapshot(), repository.snapshot());
        assertEquals("vertex", repository.snapshot()
                .find(ShaderResourceId.parse("examplemod:post/contrast"), ShaderStage.VERTEX)
                .orElseThrow());
        assertEquals("include", repository.snapshot()
                .findInclude(ShaderResourceId.parse("examplemod:common/color"))
                .orElseThrow());
    }

    @Test
    void failedAssetReadDoesNotPublishPartialGeneration() {
        ShaderSourceRepository repository = new ShaderSourceRepository();
        var original = repository.publish(ShaderSourceMap.builder()
                .shader(ShaderResourceId.parse("examplemod:post/original"), ShaderStage.FRAGMENT, "original")
                .build());

        var failure = new IOException("simulated resource read failure");
        var broken = new ShaderSourceReload.Asset(
                "examplemod",
                "post/broken.fsh",
                () -> {
                    throw failure;
                }
        );

        var thrown = assertThrows(IllegalStateException.class, () ->
                ShaderSourceReload.publish(
                        repository,
                        List.of(asset("examplemod", "post/new.vsh", "new")),
                        List.of(broken)
                ));

        assertSame(failure, thrown.getCause());
        assertSame(original, repository.snapshot());
        assertEquals(1L, repository.snapshot().generation());
        assertTrue(repository.snapshot()
                .find(ShaderResourceId.parse("examplemod:post/new"), ShaderStage.VERTEX)
                .isEmpty());
        assertEquals("original", repository.snapshot()
                .find(ShaderResourceId.parse("examplemod:post/original"), ShaderStage.FRAGMENT)
                .orElseThrow());
    }

    @Test
    void invalidCatalogDoesNotReplaceCurrentGeneration() {
        ShaderSourceRepository repository = new ShaderSourceRepository();
        var original = repository.publish(ShaderSourceMap.builder().build());

        assertThrows(IllegalArgumentException.class, () ->
                ShaderSourceReload.publish(
                        repository,
                        List.of(
                                asset("examplemod", "post/duplicate.vsh", "first"),
                                asset("examplemod", "post/duplicate.vsh", "second")
                        ),
                        List.of()
                ));

        assertSame(original, repository.snapshot());
        assertEquals(1L, repository.snapshot().generation());
    }
}
