package dev.chunkover.shandy.api;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Resource bindings for built-in effects that have a bundled shader program.
 *
 * <p>This catalog only resolves descriptor IDs to shader resource IDs. It does
 * not register programs with a loader runtime, acquire a pipeline, or execute
 * a render pass. An empty result means that no bundled program is currently
 * provided for the descriptor.</p>
 */
public final class BuiltinEffectCatalog {
    private static final Map<String, ShaderResourceId> PROGRAMS = Map.of(
            "shandy:grayscale", new ShaderResourceId("shandy", "examples/post/grayscale"),
            "shandy:invert", new ShaderResourceId("shandy", "examples/post/invert"),
            "shandy:sepia", new ShaderResourceId("shandy", "examples/post/sepia")
    );

    private static final ShaderResourceId FULLSCREEN_COMPOSITE =
            new ShaderResourceId("shandy", "examples/post/copy");

    private BuiltinEffectCatalog() {
    }

    /** Returns the bundled identity program used to composite fullscreen output. */
    public static ShaderResourceId fullscreenCompositeProgram() {
        return FULLSCREEN_COMPOSITE;
    }

    /**
     * Resolves a built-in effect to its bundled shader program when available.
     *
     * @param effect immutable effect descriptor
     * @return the bundled shader program ID, or empty when no binding exists
     */
    public static Optional<ShaderResourceId> shaderProgram(RenderEffect effect) {
        Objects.requireNonNull(effect, "effect");
        ShaderResourceId program = PROGRAMS.get(effect.id());
        if (program == null) {
            return Optional.empty();
        }

        // A binding is valid only for the parameter shape it was authored for.
        if ((effect.id().equals("shandy:grayscale") || effect.id().equals("shandy:invert")
                || effect.id().equals("shandy:sepia")) && !effect.parameters().isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(program);
    }
}
