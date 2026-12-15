package dev.chunkover.shandy.api;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Resource and parameter bindings for built-in effect descriptors.
 *
 * <p>A parameter schema describes CPU-side validation and packing only. An
 * effect remains unavailable until it also has an executable shader binding.</p>
 */
public final class BuiltinEffectCatalog {
    private static final Map<String, ShaderResourceId> PROGRAMS = Map.of(
            "shandy:grayscale", new ShaderResourceId("shandy", "examples/post/grayscale"),
            "shandy:invert", new ShaderResourceId("shandy", "examples/post/invert"),
            "shandy:blur", new ShaderResourceId("shandy", "examples/post/blur"),
            "shandy:sepia", new ShaderResourceId("shandy", "examples/post/sepia"),
            "shandy:saturation", new ShaderResourceId("shandy", "examples/post/saturation"),
            "shandy:vignette", new ShaderResourceId("shandy", "examples/post/vignette")
    );

    private static final Map<String, EffectParameterSchema> PARAMETER_SCHEMAS = Map.of(
            "shandy:grayscale", EffectParameterSchema.empty(),
            "shandy:invert", EffectParameterSchema.empty(),
            "shandy:blur", new EffectParameterSchema(List.of(
                    new EffectParameterSchema.Field("radius", 0.0, 16.0))),
            "shandy:sepia", EffectParameterSchema.empty(),
            "shandy:saturation", new EffectParameterSchema(List.of(
                    new EffectParameterSchema.Field("saturation", 0.0, 2.0))),
            "shandy:vignette", new EffectParameterSchema(List.of(
                    new EffectParameterSchema.Field("strength", 0.0, 1.0)))
    );

    private static final ShaderResourceId FULLSCREEN_COMPOSITE =
            new ShaderResourceId("shandy", "examples/post/copy");

    private BuiltinEffectCatalog() {
    }

    /** Returns immutable declarations for every built-in executable effect. */
    public static List<EffectDefinition> definitions() {
        return PARAMETER_SCHEMAS.entrySet().stream()
                .filter(entry -> PROGRAMS.containsKey(entry.getKey()))
                .map(entry -> new EffectDefinition(
                        entry.getKey(), PROGRAMS.get(entry.getKey()), entry.getValue()))
                .sorted(java.util.Comparator.comparing(EffectDefinition::id))
                .toList();
    }

    /** Returns the bundled identity program used to composite fullscreen output. */
    public static ShaderResourceId fullscreenCompositeProgram() {
        return FULLSCREEN_COMPOSITE;
    }

    /** Returns the CPU-side parameter schema for a known built-in effect. */
    public static Optional<EffectParameterSchema> parameterSchema(RenderEffect effect) {
        Objects.requireNonNull(effect, "effect");
        return Optional.ofNullable(PARAMETER_SCHEMAS.get(effect.id()));
    }

    /**
     * Validates parameters and resolves a built-in effect's bundled shader.
     * A schema alone does not make an effect executable.
     */
    public static Optional<ShaderResourceId> shaderProgram(RenderEffect effect) {
        Objects.requireNonNull(effect, "effect");
        EffectParameterSchema schema = PARAMETER_SCHEMAS.get(effect.id());
        if (schema == null) {
            return Optional.empty();
        }
        try {
            schema.pack(effect);
        } catch (IllegalArgumentException invalidParameters) {
            return Optional.empty();
        }
        return Optional.ofNullable(PROGRAMS.get(effect.id()));
    }
}
