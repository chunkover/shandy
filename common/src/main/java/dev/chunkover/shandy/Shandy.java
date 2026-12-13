package dev.chunkover.shandy;

import dev.chunkover.shandy.api.PostProcessing;

/**
 * Shared Shandy constants and bootstrap utilities.
 */
public final class Shandy {
    public static final String MOD_ID = "shandy";
    public static final String DISPLAY_NAME = "Shandy";
    public static final System.Logger LOGGER = System.getLogger(MOD_ID);

    /** Returns the beginner-friendly post-processing builder. */
    public static PostProcessing.Builder postProcessing() {
        return PostProcessing.create();
    }

    private Shandy() {
    }
}
