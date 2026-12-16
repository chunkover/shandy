package dev.chunkover.shandy.api;

import java.util.Objects;

/**
 * Validated compute dispatch geometry.
 *
 * <p>Logical extents describe the number of elements to process. Workgroup
 * counts are rounded up, so shaders must guard invocations outside the
 * logical extent.</p>
 */
public record ComputeDispatch(
        Extent extent,
        ComputePipelineDescriptor.WorkgroupSize workgroupSize,
        WorkgroupCount workgroups
) {
    public ComputeDispatch {
        Objects.requireNonNull(extent, "extent");
        Objects.requireNonNull(workgroupSize, "workgroupSize");
        Objects.requireNonNull(workgroups, "workgroups");
    }

    public static ComputeDispatch forExtent(
            Extent extent,
            ComputePipelineDescriptor.WorkgroupSize workgroupSize,
            ComputeLimits limits
    ) {
        Objects.requireNonNull(extent, "extent");
        Objects.requireNonNull(workgroupSize, "workgroupSize");
        Objects.requireNonNull(limits, "limits");
        limits.validate(workgroupSize);

        int x = ceilDiv(extent.x(), workgroupSize.x());
        int y = ceilDiv(extent.y(), workgroupSize.y());
        int z = ceilDiv(extent.z(), workgroupSize.z());
        if (x > limits.maxWorkgroupsPerDimensionX()
                || y > limits.maxWorkgroupsPerDimensionY()
                || z > limits.maxWorkgroupsPerDimensionZ()) {
            throw new IllegalArgumentException("Compute dispatch exceeds backend workgroup-count limits");
        }
        return new ComputeDispatch(extent, workgroupSize, new WorkgroupCount(x, y, z));
    }

    private static int ceilDiv(int value, int divisor) {
        return 1 + (value - 1) / divisor;
    }

    public record Extent(int x, int y, int z) {
        public Extent {
            if (x <= 0 || y <= 0 || z <= 0) {
                throw new IllegalArgumentException("Compute logical extents must be positive");
            }
        }
    }

    public record WorkgroupCount(int x, int y, int z) {
        public WorkgroupCount {
            if (x <= 0 || y <= 0 || z <= 0) {
                throw new IllegalArgumentException("Compute workgroup counts must be positive");
            }
        }

        public long total() {
            return Math.multiplyExact(Math.multiplyExact((long) x, y), z);
        }
    }
}
