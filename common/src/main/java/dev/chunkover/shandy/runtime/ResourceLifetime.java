package dev.chunkover.shandy.runtime;

/**
 * Lifetime class used by the resource planner and backend.
 */
public enum ResourceLifetime {
    /** Borrowed from Minecraft or another integration. */
    IMPORTED,

    /** Valid only for a bounded graph execution or frame. */
    TRANSIENT,

    /** Retained across frames until explicitly disposed. */
    PERSISTENT,

    /** Retains prior-frame contents for temporal operations. */
    HISTORY,

    /** Deliberately exposed to an external consumer. */
    EXPORTED
}
