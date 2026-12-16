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
    void acceptsEmptyBindingLayout() {
        var descriptor = new ComputePipelineDescriptor(
                ShaderResourceId.parse("example:compute/no_bindings"),
                ShaderBindingLayout.empty(),
                new ComputePipelineDescriptor.WorkgroupSize(1, 1, 1));
        assertTrue(descriptor.bindings().bindings().isEmpty());
    }
}
