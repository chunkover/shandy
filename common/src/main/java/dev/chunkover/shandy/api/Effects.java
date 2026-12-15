package dev.chunkover.shandy.api;

import java.util.Map;

/**
 * Factory methods for built-in effect descriptors.
 *
 * <p>The methods create portable effect descriptions. Actual visual output
 * depends on a platform backend implementing the corresponding effect.</p>
 */
public final class Effects {
    private Effects() {
    }

    /** Creates a grayscale color-conversion effect description. */
    public static RenderEffect grayscale() {
        return new RenderEffect("shandy:grayscale", Map.of());
    }

    /** Creates a color-inversion effect description. */
    public static RenderEffect invert() {
        return new RenderEffect("shandy:invert", Map.of());
    }

    /** Creates a sepia-tone effect description. */
    public static RenderEffect sepia() {
        return new RenderEffect("shandy:sepia", Map.of());
    }

    /**
     * Creates a saturation adjustment effect.
     *
     * @param saturation saturation multiplier in the inclusive range [0, 2];
     *                   0 produces grayscale, 1 preserves the input saturation,
     *                   and 2 doubles the distance from Rec. 709 luminance
     */
    public static RenderEffect saturation(double saturation) {
        if (!Double.isFinite(saturation) || saturation < 0.0 || saturation > 2.0) {
            throw new IllegalArgumentException("saturation must be between 0 and 2");
        }
        return new RenderEffect("shandy:saturation", Map.of("saturation", saturation));
    }

    /**
     * Creates a Gaussian-style blur effect description.
     *
     * @param radius logical blur radius; must be finite and greater than zero
     */
    public static RenderEffect blur(double radius) {
        if (!Double.isFinite(radius) || radius <= 0.0 || radius > 16.0) {
            throw new IllegalArgumentException("radius must be greater than 0 and at most 16 pixels");
        }
        return new RenderEffect("shandy:blur", Map.of("radius", radius));
    }

    /**
     * Creates a bloom effect description.
     *
     * @param intensity bloom intensity; must be finite and non-negative
     */
    public static RenderEffect bloom(double intensity) {
        requireNonNegativeFinite("intensity", intensity);
        return new RenderEffect("shandy:bloom", Map.of("intensity", intensity));
    }

    /**
     * Creates a vignette effect description.
     *
     * @param strength vignette strength in the inclusive range [0, 1]
     */
    public static RenderEffect vignette(double strength) {
        if (!Double.isFinite(strength) || strength < 0.0 || strength > 1.0) {
            throw new IllegalArgumentException("strength must be between 0 and 1");
        }
        return new RenderEffect("shandy:vignette", Map.of("strength", strength));
    }

    private static void requirePositiveFinite(String name, double value) {
        if (!Double.isFinite(value) || value <= 0.0) {
            throw new IllegalArgumentException(name + " must be finite and greater than zero");
        }
    }

    private static void requireNonNegativeFinite(String name, double value) {
        if (!Double.isFinite(value) || value < 0.0) {
            throw new IllegalArgumentException(name + " must be finite and non-negative");
        }
    }
}
