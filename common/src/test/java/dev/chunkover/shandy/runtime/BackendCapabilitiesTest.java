package dev.chunkover.shandy.runtime;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class BackendCapabilitiesTest {
    @Test
    void reportsOnlyExplicitlyDeclaredCapabilities() {
        BackendCapabilities capabilities = BackendCapabilities.of(
                RenderCapability.CUSTOM_RENDER_PASSES,
                RenderCapability.OFFSCREEN_RENDER_TARGETS
        );

        assertTrue(capabilities.supports(RenderCapability.CUSTOM_RENDER_PASSES));
        assertFalse(capabilities.supports(RenderCapability.DEPTH_INPUT));
        assertTrue(capabilities.supportsAll(Set.of(
                RenderCapability.CUSTOM_RENDER_PASSES,
                RenderCapability.OFFSCREEN_RENDER_TARGETS
        )));
    }

    @Test
    void doesNotExposeMutableCapabilitySet() {
        BackendCapabilities capabilities = BackendCapabilities.of(
                RenderCapability.CUSTOM_RENDER_PASSES
        );

        assertThrows(UnsupportedOperationException.class,
                () -> capabilities.supported().clear());
    }

    @Test
    void rejectsNullCapabilities() {
        Set<RenderCapability> values = new java.util.HashSet<>();
        values.add(RenderCapability.CUSTOM_RENDER_PASSES);
        values.add(null);

        assertThrows(IllegalArgumentException.class, () -> new BackendCapabilities(values));
    }
}
