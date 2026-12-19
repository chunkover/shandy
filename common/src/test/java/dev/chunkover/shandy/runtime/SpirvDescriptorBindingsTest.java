package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.RenderResourceDescriptor;
import dev.chunkover.shandy.api.ShaderBindingLayout;
import dev.chunkover.shandy.api.ShaderStage;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SpirvDescriptorBindingsTest {
    private static ByteBuffer module(int set, int binding, int storageClass) {
        return ByteBuffer.allocateDirect(26 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(5).putInt(0)
                .putInt((4 << 16) | 71).putInt(4).putInt(33).putInt(binding) // Binding
                .putInt((4 << 16) | 71).putInt(4).putInt(34).putInt(set) // DescriptorSet
                .putInt((3 << 16) | 71).putInt(2).putInt(2) // Block
                .putInt((2 << 16) | 30).putInt(2) // OpTypeStruct
                .putInt((4 << 16) | 32).putInt(3).putInt(storageClass).putInt(2) // OpTypePointer
                .putInt((4 << 16) | 59).putInt(3).putInt(4).putInt(storageClass) // OpVariable
                .flip();
    }

    private static ShaderBindingLayout uniformLayout(int set, int binding) {
        return new ShaderBindingLayout(java.util.List.of(
                ShaderBindingLayout.Binding.uniformBuffer("parameters", set, binding, 16,
                        Set.of(ShaderStage.COMPUTE))));
    }

    @Test
    void validatesExactDescriptorLocationAndUniformStorageClass() {
        var descriptors = SpirvDescriptorBindings.validate(module(0, 2, 2), uniformLayout(0, 2));
        assertEquals(1, descriptors.size());
        assertEquals(4, descriptors.getFirst().variableId());
    }

    private static ByteBuffer sampledImageModule() {
        return ByteBuffer.allocateDirect(30 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(5).putInt(0)
                .putInt((4 << 16) | 71).putInt(4).putInt(33).putInt(2)
                .putInt((4 << 16) | 71).putInt(4).putInt(34).putInt(0)
                .putInt((9 << 16) | 25).putInt(2).putInt(1).putInt(1).putInt(0)
                .putInt(0).putInt(0).putInt(1).putInt(0) // OpTypeImage, sampled image
                .putInt((4 << 16) | 32).putInt(3).putInt(0).putInt(2)
                .putInt((4 << 16) | 59).putInt(3).putInt(4).putInt(0)
                .flip();
    }

    @Test
    void rejectsSampledImageWhenUniformBufferWasDeclared() {
        assertThrows(IllegalArgumentException.class,
                () -> SpirvDescriptorBindings.validate(sampledImageModule(), uniformLayout(0, 2)));
    }

    @Test
    void rejectsMissingDeclaredDescriptor() {
        assertThrows(IllegalArgumentException.class,
                () -> SpirvDescriptorBindings.validate(module(0, 1, 2), uniformLayout(0, 2)));
    }

    @Test
    void rejectsUndeclaredDescriptor() {
        assertThrows(IllegalArgumentException.class,
                () -> SpirvDescriptorBindings.validate(module(0, 2, 2), ShaderBindingLayout.empty()));
    }

    @Test
    void rejectsIncompatibleStorageClass() {
        assertThrows(IllegalArgumentException.class,
                () -> SpirvDescriptorBindings.validate(module(0, 2, 12), uniformLayout(0, 2)));
    }

    @Test
    void rejectsDescriptorVariableMissingOneDecoration() {
        ByteBuffer malformed = ByteBuffer.allocateDirect(22 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(5).putInt(0)
                .putInt((4 << 16) | 71).putInt(4).putInt(33).putInt(0)
                .putInt((3 << 16) | 71).putInt(2).putInt(2)
                .putInt((2 << 16) | 30).putInt(2)
                .putInt((4 << 16) | 32).putInt(3).putInt(2).putInt(2)
                .putInt((4 << 16) | 59).putInt(3).putInt(4).putInt(2)
                .flip();
        assertThrows(IllegalArgumentException.class, () -> SpirvDescriptorBindings.inspect(malformed));
    }
}
