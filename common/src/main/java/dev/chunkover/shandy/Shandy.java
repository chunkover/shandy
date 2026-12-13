package dev.chunkover.shandy;

import dev.chunkover.shandy.api.BuiltinEffectCatalog;
import dev.chunkover.shandy.api.EffectDefinition;
import dev.chunkover.shandy.api.EffectRegistry;
import dev.chunkover.shandy.api.PostProcessing;
import dev.chunkover.shandy.api.ShandyEffectProvider;

import java.util.Objects;
import java.util.Optional;

/**
 * Shared Shandy constants and bootstrap utilities.
 */
public final class Shandy {
    public static final String MOD_ID = "shandy";
    public static final String DISPLAY_NAME = "Shandy";
    public static final System.Logger LOGGER = System.getLogger(MOD_ID);

    private static final EffectRegistry EFFECTS = createEffectRegistry();

    /** Returns the beginner-friendly post-processing builder. */
    public static PostProcessing.Builder postProcessing() {
        return PostProcessing.create();
    }

    /**
     * Registers effects contributed by another mod. Call this from that mod's
     * client initialization, after Shandy has initialized. Registration is
     * metadata-only and does not allocate GPU resources.
     */
    public static void registerEffects(ShandyEffectProvider provider) {
        Objects.requireNonNull(provider, "provider").register(EFFECTS);
    }

    /** Returns a registered effect definition, primarily for diagnostics and integrations. */
    public static Optional<EffectDefinition> findEffect(String id) {
        return EFFECTS.find(id);
    }

    private static EffectRegistry createEffectRegistry() {
        EffectRegistry registry = new EffectRegistry();
        BuiltinEffectCatalog.definitions().forEach(registry::registerBuiltin);
        return registry;
    }

    private Shandy() {
    }
}
