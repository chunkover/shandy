package dev.chunkover.shandy.api;

import java.util.Objects;

/**
 * Immutable declaration binding a public effect ID to a shader program and
 * validated parameter schema.
 *
 * <p>The first extension tier supports one fullscreen color pass. Shandy owns
 * compilation, reload, GPU resources, and execution; providers supply the
 * shader assets and this metadata.</p>
 */
public record EffectDefinition(
        String id,
        ShaderResourceId program,
        EffectParameterSchema parameters
) {
    public EffectDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(program, "program");
        Objects.requireNonNull(parameters, "parameters");
        ShaderResourceId.parse(id);
    }

    /** Declares a fullscreen effect with the supplied parameter schema. */
    public static EffectDefinition fullscreen(
            String id,
            ShaderResourceId program,
            EffectParameterSchema parameters
    ) {
        return new EffectDefinition(id, program, parameters);
    }

    /** Validates and packs the parameter values for this effect. */
    public EffectParameterBlock pack(RenderEffect effect) {
        Objects.requireNonNull(effect, "effect");
        if (!id.equals(effect.id())) {
            throw new IllegalArgumentException("Effect definition " + id
                    + " cannot resolve descriptor " + effect.id());
        }
        return parameters.pack(effect);
    }
}
