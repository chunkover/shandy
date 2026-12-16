package dev.chunkover.shandy.api;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ComputePipelineDescriptorTest {
    @Test
    void acceptsComputeOnlyBindingsAndDeclaredWorkgroupSize() {
        var layout = new ShaderBindingLayout(List.of(
                ShaderBindingLayout.Binding.storageBuffer(
                        "particles", 0, 0, 16,
                        ShaderBindingLayout.Access.READ_WRITE,
                        Set.of(ShaderStage.COMPUTE))));
        var descriptor = new ComputePipelineDescriptor(
                ShaderResourceId.parse("example:compute/particles"),
                layout,
                new ComputePipelineDescriptor.WorkgroupSize(8, 4, 2));

        assertEquals(64, descriptor.workgroupSize().invocationCount());
        assertEquals(ShaderStage.COMPUTE,
                descriptor.bindings().bindings().getFirst().visibility().iterator().next());
    }

    @Test
    void rejectsGraphicsStageVisibilityInComputePipeline() {
        var layout = new ShaderBindingLayout(List.of(
                ShaderBindingLayout.Binding.uniformBuffer(
                        "frame", 0, 0, 16,
                        Set.of(ShaderStage.VERTEX, ShaderStage.COMPUTE))));

        assertThrows(IllegalArgumentException.class, () -> new ComputePipelineDescriptor(
                ShaderResourceId.parse("example:compute/invalid"),
                layout,
                new ComputePipelineDescriptor.WorkgroupSize(1, 1, 1)));
    }

    @Test
    void validatesWorkgroupDimensionsAndOverflow() {
        assertThrows(IllegalArgumentException.class,
                () -> new ComputePipelineDescriptor.WorkgroupSize(0, 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new ComputePipelineDescriptor.WorkgroupSize(Integer.MAX_VALUE,
                        Integer.MAX_VALUE, Integer.MAX_VALUE));
        assertEquals(1L, new ComputePipelineDescriptor.WorkgroupSize(1, 1, 1).invocationCount());
    }


    @Test
    void plansRoundedUpDispatchCountsForLogicalExtent() {
        var descriptor = new ComputePipelineDescriptor(
                ShaderResourceId.parse("example:compute/tiles"),
                ShaderBindingLayout.empty(),
                new ComputePipelineDescriptor.WorkgroupSize(8, 4, 2));

        var dispatch = descriptor.dispatchFor(
                new ComputeDispatch.Extent(17, 9, 3),
                new ComputeLimits(256, 256, 64, 256, 65535, 65535, 65535));

        assertEquals(new ComputeDispatch.WorkgroupCount(3, 3, 2), dispatch.workgroups());
        assertEquals(18, dispatch.workgroups().total());
        assertEquals(new ComputeDispatch.Extent(17, 9, 3), dispatch.extent());
    }

    @Test
    void rejectsWorkgroupsThatExceedPerAxisOrInvocationLimits() {
        var size = new ComputePipelineDescriptor.WorkgroupSize(16, 8, 1);
        var axisLimited = new ComputeLimits(8, 256, 64, 256, 65535, 65535, 65535);
        var invocationLimited = new ComputeLimits(256, 256, 64, 64, 65535, 65535, 65535);

        assertThrows(IllegalArgumentException.class, () -> ComputeDispatch.forExtent(
                new ComputeDispatch.Extent(1, 1, 1), size, axisLimited));
        assertThrows(IllegalArgumentException.class, () -> ComputeDispatch.forExtent(
                new ComputeDispatch.Extent(1, 1, 1), size, invocationLimited));
    }

    @Test
    void rejectsDispatchCountsBeyondBackendLimits() {
        var limits = new ComputeLimits(256, 256, 64, 256, 2, 2, 2);
        assertThrows(IllegalArgumentException.class, () -> ComputeDispatch.forExtent(
                new ComputeDispatch.Extent(17, 1, 1),
                new ComputePipelineDescriptor.WorkgroupSize(8, 1, 1), limits));
    }

    @Test
    void rejectsNonPositiveLogicalExtentsAndLimits() {
        assertThrows(IllegalArgumentException.class, () -> new ComputeDispatch.Extent(0, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new ComputeLimits(0, 1, 1, 1, 1, 1, 1));
    }

    @Test
    void acceptsEmptyBindingLayout() {
        var descriptor = new ComputePipelineDescriptor(
                ShaderResourceId.parse("example:compute/no_bindings"),
                ShaderBindingLayout.empty(),
                new ComputePipelineDescriptor.WorkgroupSize(1, 1, 1));
        assertTrue(descriptor.bindings().bindings().isEmpty());
    }
}
