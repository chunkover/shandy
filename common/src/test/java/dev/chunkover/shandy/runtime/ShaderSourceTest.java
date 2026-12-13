package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;
import dev.chunkover.shandy.api.ShaderStage;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class ShaderSourceTest {
    @Test
    void resolvesStageSpecificSourceByNamespacedId() {
        ShaderResourceId id = new ShaderResourceId("shandy", "post/fullscreen");
        ShaderSource source = (requestedId, stage) -> {
            if (requestedId.equals(id) && stage == ShaderStage.VERTEX) {
                return Optional.of("#version 150\\nvoid main() {}");
            }
            return Optional.empty();
        };

        assertTrue(source.find(id, ShaderStage.VERTEX).orElseThrow().contains("void main"));
        assertTrue(source.find(id, ShaderStage.FRAGMENT).isEmpty());
    }
}
