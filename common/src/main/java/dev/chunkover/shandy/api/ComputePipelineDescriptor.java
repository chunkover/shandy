package dev.chunkover.shandy.api;

import java.util.Objects;

/**
 * Loader-neutral description of a compute pipeline.
 *
 * <p>This descriptor records the source identity, resource binding contract,
 * and declared workgroup dimensions. It does not compile a native pipeline,
 * infer shader local-size declarations, or dispatch work.</p>
 */
public record ComputePipelineDescriptor(
        ShaderResourceId shader,
        ShaderBindingLayout bindings,
        WorkgroupSize workgroupSize
) {
    public ComputePipelineDescriptor {
        Objects.requireNonNull(shader, "shader");
        Objects.requireNonNull(bindings, "bindings");
        Objects.requireNonNull(workgroupSize, "workgroupSize");
        for (ShaderBindingLayout.Binding binding : bindings.bindings()) {
            if (!binding.visibility().equals(java.util.Set.of(ShaderStage.COMPUTE))) {
                throw new IllegalArgumentException(
                        "Compute pipeline bindings must be visible only to COMPUTE: " + binding.name());
            }
        }
    }

    /**
     * Resolves a logical workload extent into backend-valid workgroup counts.
     * The supplied limits must come from the active compute backend.
     */
    public ComputeDispatch dispatchFor(ComputeDispatch.Extent extent, ComputeLimits limits) {
        return ComputeDispatch.forExtent(extent, workgroupSize, limits);
    }

    /** Declared local invocation dimensions for one workgroup. */
    public record WorkgroupSize(int x, int y, int z) {
        public WorkgroupSize {
            if (x <= 0 || y <= 0 || z <= 0) {
                throw new IllegalArgumentException("Workgroup dimensions must be positive");
            }
            try {
                Math.multiplyExact(Math.multiplyExact((long) x, y), z);
            } catch (ArithmeticException overflow) {
                throw new IllegalArgumentException("Workgroup invocation count overflows a 64-bit integer",
                        overflow);
            }
        }

        public long invocationCount() {
            return (long) x * y * z;
        }
    }
}
