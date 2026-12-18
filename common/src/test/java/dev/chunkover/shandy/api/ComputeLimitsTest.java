package dev.chunkover.shandy.api;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ComputeLimitsTest {
    private static final ComputeLimits LIMITS = new ComputeLimits(1024, 1024, 64, 1024, 65535, 65535, 65535);

    @Test
    void acceptsWorkgroupDimensionsAndInvocationCountAtLimits() {
        assertDoesNotThrow(() -> LIMITS.validate(new ComputePipelineDescriptor.WorkgroupSize(32, 32, 1)));
    }

    @Test
    void rejectsWorkgroupDimensionAboveDeviceLimit() {
        assertThrows(IllegalArgumentException.class,
                () -> LIMITS.validate(new ComputePipelineDescriptor.WorkgroupSize(1025, 1, 1)));
    }

    @Test
    void rejectsWorkgroupInvocationCountAboveDeviceLimit() {
        assertThrows(IllegalArgumentException.class,
                () -> LIMITS.validate(new ComputePipelineDescriptor.WorkgroupSize(33, 32, 1)));
    }

    @Test
    void validatesDispatchGroupCountsPerDimension() {
        assertDoesNotThrow(() -> LIMITS.validateWorkgroupCount(65535, 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> LIMITS.validateWorkgroupCount(65536, 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> LIMITS.validateWorkgroupCount(1, 65536, 1));
        assertThrows(IllegalArgumentException.class,
                () -> LIMITS.validateWorkgroupCount(1, 1, 65536));
        assertThrows(IllegalArgumentException.class,
                () -> LIMITS.validateWorkgroupCount(0, 1, 1));
    }
}
