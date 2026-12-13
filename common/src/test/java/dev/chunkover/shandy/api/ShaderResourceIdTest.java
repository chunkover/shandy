package dev.chunkover.shandy.api;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShaderResourceIdTest {
    @Test
    void parsesAndFormatsNamespacedIds() {
        ShaderResourceId id = ShaderResourceId.parse("shandy:post/fullscreen");

        assertEquals("shandy", id.namespace());
        assertEquals("post/fullscreen", id.path());
        assertEquals("shandy:post/fullscreen", id.toString());
    }

    @Test
    void rejectsMalformedIds() {
        assertThrows(IllegalArgumentException.class, () -> ShaderResourceId.parse("fullscreen"));
        assertThrows(IllegalArgumentException.class, () -> ShaderResourceId.parse("a:b:c"));
        assertThrows(IllegalArgumentException.class, () -> ShaderResourceId.parse("shandy:"));
        assertThrows(IllegalArgumentException.class, () -> ShaderResourceId.parse(":shader"));
    }

    @Test
    void rejectsTraversalAndAbsolutePaths() {
        assertThrows(IllegalArgumentException.class, () -> new ShaderResourceId("shandy", "../outside"));
        assertThrows(IllegalArgumentException.class, () -> new ShaderResourceId("shandy", "post/../outside"));
        assertThrows(IllegalArgumentException.class, () -> new ShaderResourceId("shandy", "/post/fullscreen"));
        assertThrows(IllegalArgumentException.class, () -> new ShaderResourceId("shandy", "post//fullscreen"));
    }

    @Test
    void rejectsInvalidNamespaceAndPathCharacters() {
        assertThrows(IllegalArgumentException.class, () -> new ShaderResourceId("Shandy", "post/fullscreen"));
        assertThrows(IllegalArgumentException.class, () -> new ShaderResourceId("shandy", "post/FullScreen"));
        assertThrows(IllegalArgumentException.class, () -> new ShaderResourceId("shandy", "post/fullscreen.glsl?raw"));
    }
}
