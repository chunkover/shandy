package dev.chunkover.shandy.api;

/**
 * Explicit limits required to validate a compute dispatch before native
 * pipeline creation or command recording.
 *
 * <p>Backends must populate this from queried device limits rather than
 * assuming a particular graphics API's defaults.</p>
 */
public record ComputeLimits(
        int maxWorkgroupSizeX,
        int maxWorkgroupSizeY,
        int maxWorkgroupSizeZ,
        long maxWorkgroupInvocations,
        int maxWorkgroupsPerDimensionX,
        int maxWorkgroupsPerDimensionY,
        int maxWorkgroupsPerDimensionZ
) {
    public ComputeLimits {
        if (maxWorkgroupSizeX <= 0 || maxWorkgroupSizeY <= 0 || maxWorkgroupSizeZ <= 0
                || maxWorkgroupInvocations <= 0
                || maxWorkgroupsPerDimensionX <= 0
                || maxWorkgroupsPerDimensionY <= 0
                || maxWorkgroupsPerDimensionZ <= 0) {
            throw new IllegalArgumentException("Compute limits must all be positive");
        }
    }

    /** Conservative WebGPU-compatible limits; this is not a device query. */
    public static ComputeLimits conservativeDefaults() {
        return new ComputeLimits(256, 256, 64, 256, 65535, 65535, 65535);
    }

    public void validateWorkgroupCount(int x, int y, int z) {
        if (x <= 0 || y <= 0 || z <= 0) {
            throw new IllegalArgumentException("Compute workgroup counts must all be positive");
        }
        if (x > maxWorkgroupsPerDimensionX || y > maxWorkgroupsPerDimensionY
                || z > maxWorkgroupsPerDimensionZ) {
            throw new IllegalArgumentException("Compute dispatch exceeds backend workgroup-count limits");
        }
    }

    public void validate(ComputePipelineDescriptor.WorkgroupSize size) {
        if (size.x() > maxWorkgroupSizeX || size.y() > maxWorkgroupSizeY
                || size.z() > maxWorkgroupSizeZ) {
            throw new IllegalArgumentException("Compute workgroup dimensions exceed backend limits");
        }
        if (size.invocationCount() > maxWorkgroupInvocations) {
            throw new IllegalArgumentException("Compute workgroup invocation count exceeds backend limit");
        }
    }
}
