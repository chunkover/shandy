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
    void rejectsDuplicateTypeIdsAcrossDifferentSpirvTypeDeclarations() {
        ByteBuffer malformed = ByteBuffer.allocateDirect(10 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(4).putInt(0)
                .putInt((3 << 16) | 22).putInt(2).putInt(32) // OpTypeFloat %2
                .putInt((2 << 16) | 26).putInt(2) // OpTypeSampler %2
                .flip();
        assertThrows(IllegalArgumentException.class, () -> SpirvDescriptorBindings.inspect(malformed));
    }

    @Test
    void rejectsDuplicateConstantIdAgainstTypeDeclaration() {
        ByteBuffer malformed = ByteBuffer.allocateDirect(13 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(5).putInt(0)
                .putInt((4 << 16) | 21).putInt(2).putInt(32).putInt(0) // OpTypeInt %2
                .putInt((4 << 16) | 43).putInt(2).putInt(2).putInt(1) // OpConstant %2
                .flip();
        assertThrows(IllegalArgumentException.class, () -> SpirvDescriptorBindings.inspect(malformed));
    }

    @Test
    void rejectsDuplicateArithmeticResultIdAgainstTypeDeclaration() {
        ByteBuffer malformed = ByteBuffer.allocateDirect(14 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(6).putInt(0)
                .putInt((4 << 16) | 21).putInt(2).putInt(32).putInt(1) // OpTypeInt %2
                .putInt((5 << 16) | 128).putInt(2).putInt(2).putInt(3).putInt(4) // OpIAdd result %2
                .flip();
        assertThrows(IllegalArgumentException.class, () -> SpirvDescriptorBindings.inspect(malformed));
    }

    @Test
    void rejectsDuplicateFunctionResultIdAgainstTypeDeclaration() {
        ByteBuffer malformed = ByteBuffer.allocateDirect(15 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(5).putInt(0)
                .putInt((2 << 16) | 19).putInt(2) // OpTypeVoid %2
                .putInt((3 << 16) | 33).putInt(3).putInt(2) // OpTypeFunction %3
                .putInt((5 << 16) | 54).putInt(2).putInt(3).putInt(0).putInt(3) // OpFunction result %3
                .flip();
        assertThrows(IllegalArgumentException.class, () -> SpirvDescriptorBindings.inspect(malformed));
    }

    @Test
    void rejectsDuplicateVariableIdAgainstTypeDeclaration() {
        ByteBuffer malformed = ByteBuffer.allocateDirect(13 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(5).putInt(0)
                .putInt((4 << 16) | 32).putInt(2).putInt(2).putInt(2) // OpTypePointer %2
                .putInt((4 << 16) | 59).putInt(2).putInt(2).putInt(2) // OpVariable %2
                .flip();
        assertThrows(IllegalArgumentException.class, () -> SpirvDescriptorBindings.inspect(malformed));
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

    private static ByteBuffer uniformVec4Module() {
        return ByteBuffer.allocateDirect(64 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(7).putInt(0)
                .putInt((4 << 16) | 71).putInt(4).putInt(33).putInt(2)
                .putInt((4 << 16) | 71).putInt(4).putInt(34).putInt(0)
                .putInt((3 << 16) | 71).putInt(2).putInt(2)
                .putInt((5 << 16) | 72).putInt(2).putInt(0).putInt(35).putInt(0)
                .putInt((3 << 16) | 22).putInt(5).putInt(32)
                .putInt((4 << 16) | 23).putInt(6).putInt(5).putInt(4)
                .putInt((3 << 16) | 30).putInt(2).putInt(6)
                .putInt((4 << 16) | 32).putInt(3).putInt(2).putInt(2)
                .putInt((4 << 16) | 59).putInt(3).putInt(4).putInt(2)
                .flip();
    }

    @Test
    void reflectsVectorMemberOffsetAndValidatesMinimumBindingSize() {
        var descriptors = SpirvDescriptorBindings.validate(uniformVec4Module(), uniformLayout(0, 2));
        assertEquals(16, descriptors.getFirst().bufferSize());
    }

    private static ByteBuffer uniformArrayModule() {
        return ByteBuffer.allocateDirect(80 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(10).putInt(0)
                .putInt((4 << 16) | 71).putInt(4).putInt(33).putInt(2)
                .putInt((4 << 16) | 71).putInt(4).putInt(34).putInt(0)
                .putInt((3 << 16) | 71).putInt(2).putInt(2)
                .putInt((4 << 16) | 71).putInt(9).putInt(6).putInt(16)
                .putInt((5 << 16) | 72).putInt(2).putInt(0).putInt(35).putInt(0)
                .putInt((3 << 16) | 22).putInt(5).putInt(32)
                .putInt((4 << 16) | 23).putInt(6).putInt(5).putInt(4)
                .putInt((4 << 16) | 21).putInt(8).putInt(32).putInt(0)
                .putInt((4 << 16) | 43).putInt(8).putInt(7).putInt(3)
                .putInt((4 << 16) | 28).putInt(9).putInt(6).putInt(7)
                .putInt((3 << 16) | 30).putInt(2).putInt(9)
                .putInt((4 << 16) | 32).putInt(3).putInt(2).putInt(2)
                .putInt((4 << 16) | 59).putInt(3).putInt(4).putInt(2)
                .flip();
    }

    private static ByteBuffer uniformMatrixModule() {
        return ByteBuffer.allocateDirect(80 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(8).putInt(0)
                .putInt((4 << 16) | 71).putInt(4).putInt(33).putInt(2)
                .putInt((4 << 16) | 71).putInt(4).putInt(34).putInt(0)
                .putInt((3 << 16) | 71).putInt(2).putInt(2)
                .putInt((5 << 16) | 72).putInt(2).putInt(0).putInt(7).putInt(16)
                .putInt((5 << 16) | 72).putInt(2).putInt(0).putInt(35).putInt(0)
                .putInt((4 << 16) | 72).putInt(2).putInt(0).putInt(5)
                .putInt((3 << 16) | 22).putInt(5).putInt(32)
                .putInt((4 << 16) | 23).putInt(6).putInt(5).putInt(4)
                .putInt((4 << 16) | 24).putInt(7).putInt(6).putInt(4)
                .putInt((3 << 16) | 30).putInt(2).putInt(7)
                .putInt((4 << 16) | 32).putInt(3).putInt(2).putInt(2)
                .putInt((4 << 16) | 59).putInt(3).putInt(4).putInt(2)
                .flip();
    }

    @Test
    void reflectsArrayStrideAndConstantArrayLength() {
        ShaderBindingLayout layout = new ShaderBindingLayout(java.util.List.of(
                ShaderBindingLayout.Binding.uniformBuffer("parameters", 0, 2, 48,
                        Set.of(ShaderStage.COMPUTE))));
        assertEquals(48, SpirvDescriptorBindings.validate(uniformArrayModule(), layout).getFirst().bufferSize());
    }

    @Test
    void reflectsMatrixStrideAndColumnMajorExtent() {
        ShaderBindingLayout layout = new ShaderBindingLayout(java.util.List.of(
                ShaderBindingLayout.Binding.uniformBuffer("parameters", 0, 2, 64,
                        Set.of(ShaderStage.COMPUTE))));
        assertEquals(64, SpirvDescriptorBindings.validate(uniformMatrixModule(), layout).getFirst().bufferSize());
    }

    @Test
    void rejectsBindingMinimumSmallerThanReflectedBufferLayout() {
        ShaderBindingLayout tooSmall = new ShaderBindingLayout(java.util.List.of(
                ShaderBindingLayout.Binding.uniformBuffer("parameters", 0, 2, 8,
                        Set.of(ShaderStage.COMPUTE))));
        assertThrows(IllegalArgumentException.class,
                () -> SpirvDescriptorBindings.validate(uniformVec4Module(), tooSmall));
    }

    @Test
    void rejectsSampledImageWhenUniformBufferWasDeclared() {
        assertThrows(IllegalArgumentException.class,
                () -> SpirvDescriptorBindings.validate(sampledImageModule(), uniformLayout(0, 2)));
    }

    private static ByteBuffer runtimeArrayBufferModule(boolean storageBuffer, boolean runtimeArrayLast,
            boolean includeStride) {
        int storageClass = storageBuffer ? 12 : 2;
        int instructions = 5 + 4 + 3 + (includeStride ? 4 : 0) + 5
                + (runtimeArrayLast ? 5 : 5) + 4 + 4 + 3 + 4 + 4;
        ByteBuffer module = ByteBuffer.allocateDirect(100 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(10).putInt(0)
                .putInt((4 << 16) | 71).putInt(9).putInt(33).putInt(2)
                .putInt((4 << 16) | 71).putInt(9).putInt(34).putInt(0)
                .putInt((3 << 16) | 71).putInt(6).putInt(2);
        if (includeStride) module.putInt((4 << 16) | 71).putInt(5).putInt(6).putInt(16);
        module.putInt((5 << 16) | 72).putInt(6).putInt(0).putInt(35).putInt(0);
        if (runtimeArrayLast) {
            module.putInt((5 << 16) | 72).putInt(6).putInt(1).putInt(35).putInt(16);
        } else {
            module.putInt((5 << 16) | 72).putInt(6).putInt(1).putInt(35).putInt(16);
        }
        module.putInt((3 << 16) | 22).putInt(1).putInt(32)
                .putInt((4 << 16) | 23).putInt(2).putInt(1).putInt(4)
                .putInt((3 << 16) | 29).putInt(5).putInt(2);
        if (runtimeArrayLast) {
            module.putInt((4 << 16) | 30).putInt(6).putInt(1).putInt(5);
        } else {
            module.putInt((4 << 16) | 30).putInt(6).putInt(5).putInt(1);
        }
        module.putInt((4 << 16) | 32).putInt(7).putInt(storageClass).putInt(6)
                .putInt((4 << 16) | 59).putInt(7).putInt(9).putInt(storageClass);
        module.flip();
        return module;
    }

    private static ShaderBindingLayout runtimeStorageBufferLayout() {
        return new ShaderBindingLayout(java.util.List.of(
                ShaderBindingLayout.Binding.storageBuffer("runtime_data", 0, 2, 16,
                        ShaderBindingLayout.Access.READ_WRITE, Set.of(ShaderStage.COMPUTE))));
    }

    @Test
    void acceptsRuntimeArrayAsFinalStorageBufferMember() {
        var descriptors = SpirvDescriptorBindings.validate(runtimeArrayBufferModule(true, true, true),
                runtimeStorageBufferLayout());
        assertEquals(16, descriptors.getFirst().bufferSize());
    }

    private static ByteBuffer runtimeMatrixArrayBufferModule() {
        return ByteBuffer.allocateDirect(96 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(9).putInt(0)
                .putInt((4 << 16) | 71).putInt(6).putInt(33).putInt(2)
                .putInt((4 << 16) | 71).putInt(6).putInt(34).putInt(0)
                .putInt((3 << 16) | 71).putInt(2).putInt(2)
                .putInt((4 << 16) | 71).putInt(8).putInt(6).putInt(64)
                .putInt((5 << 16) | 72).putInt(2).putInt(0).putInt(7).putInt(16)
                .putInt((4 << 16) | 72).putInt(2).putInt(0).putInt(5)
                .putInt((5 << 16) | 72).putInt(2).putInt(0).putInt(35).putInt(0)
                .putInt((3 << 16) | 22).putInt(1).putInt(32)
                .putInt((4 << 16) | 23).putInt(3).putInt(1).putInt(4)
                .putInt((4 << 16) | 24).putInt(4).putInt(3).putInt(4)
                .putInt((3 << 16) | 29).putInt(8).putInt(4)
                .putInt((3 << 16) | 30).putInt(2).putInt(8)
                .putInt((4 << 16) | 32).putInt(5).putInt(12).putInt(2)
                .putInt((4 << 16) | 59).putInt(5).putInt(6).putInt(12)
                .flip();
    }

    @Test
    void rejectsRecursiveBufferValueTypes() {
        ByteBuffer recursive = ByteBuffer.allocateDirect(32 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(4).putInt(0)
                .putInt((5 << 16) | 72).putInt(2).putInt(0).putInt(35).putInt(0)
                .putInt((3 << 16) | 30).putInt(2).putInt(2)
                .flip();
        assertThrows(IllegalArgumentException.class,
                () -> SpirvBufferLayout.requiredSize(recursive, 2, false));
    }

    @Test
    void rejectsUndefinedBufferMemberTypeIds() {
        ByteBuffer malformed = ByteBuffer.allocateDirect(32 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(4).putInt(0)
                .putInt((5 << 16) | 72).putInt(2).putInt(0).putInt(35).putInt(0)
                .putInt((3 << 16) | 30).putInt(2).putInt(3)
                .flip();
        assertThrows(IllegalArgumentException.class,
                () -> SpirvBufferLayout.requiredSize(malformed, 2, false));
    }

    @Test
    void rejectsBufferTypeIdsOutsideModuleBound() {
        ByteBuffer malformed = ByteBuffer.allocateDirect(32 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(4).putInt(0)
                .putInt((3 << 16) | 22).putInt(4).putInt(32)
                .putInt((3 << 16) | 30).putInt(2).putInt(4)
                .flip();
        assertThrows(IllegalArgumentException.class,
                () -> SpirvBufferLayout.requiredSize(malformed, 2, false));
    }

    @Test
    void validatesMatrixStrideForRuntimeArrayElements() {
        var descriptor = SpirvDescriptorBindings.inspect(runtimeMatrixArrayBufferModule()).getFirst();
        assertEquals(0, descriptor.bufferSize());
    }

    @Test
    void rejectsRuntimeArrayInUniformBuffer() {
        assertThrows(IllegalArgumentException.class,
                () -> SpirvDescriptorBindings.inspect(runtimeArrayBufferModule(false, true, true)));
    }

    @Test
    void rejectsRuntimeArrayBeforeAnotherStructMember() {
        assertThrows(IllegalArgumentException.class,
                () -> SpirvDescriptorBindings.inspect(runtimeArrayBufferModule(true, false, true)));
    }

    @Test
    void rejectsRuntimeArrayWithoutArrayStride() {
        assertThrows(IllegalArgumentException.class,
                () -> SpirvDescriptorBindings.inspect(runtimeArrayBufferModule(true, true, false)));
    }

    private static ByteBuffer nestedStructBufferModule(boolean arrayOfNestedStructs) {
        ByteBuffer module = ByteBuffer.allocateDirect(128 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(13).putInt(0)
                .putInt((4 << 16) | 71).putInt(4).putInt(33).putInt(2)
                .putInt((4 << 16) | 71).putInt(4).putInt(34).putInt(0)
                .putInt((3 << 16) | 71).putInt(2).putInt(2)
                .putInt((5 << 16) | 72).putInt(2).putInt(0).putInt(35).putInt(0)
                .putInt((5 << 16) | 72).putInt(6).putInt(0).putInt(35).putInt(0)
                .putInt((3 << 16) | 22).putInt(7).putInt(32)
                .putInt((4 << 16) | 23).putInt(8).putInt(7).putInt(4)
                .putInt((3 << 16) | 30).putInt(6).putInt(8);
        if (arrayOfNestedStructs) {
            module.putInt((4 << 16) | 71).putInt(9).putInt(6).putInt(16)
                    .putInt((4 << 16) | 21).putInt(10).putInt(32).putInt(0)
                    .putInt((4 << 16) | 43).putInt(10).putInt(11).putInt(3)
                    .putInt((4 << 16) | 28).putInt(9).putInt(6).putInt(11)
                    .putInt((3 << 16) | 30).putInt(2).putInt(9);
        } else {
            module.putInt((3 << 16) | 30).putInt(2).putInt(6);
        }
        module.putInt((4 << 16) | 32).putInt(3).putInt(2).putInt(2)
                .putInt((4 << 16) | 59).putInt(3).putInt(4).putInt(2)
                .flip();
        return module;
    }

    @Test
    void reflectsNestedStructMemberSize() {
        var layout = new ShaderBindingLayout(java.util.List.of(
                ShaderBindingLayout.Binding.uniformBuffer("nested", 0, 2, 16,
                        Set.of(ShaderStage.COMPUTE))));
        assertEquals(16, SpirvDescriptorBindings.validate(nestedStructBufferModule(false), layout)
                .getFirst().bufferSize());
    }

    @Test
    void reflectsArrayOfNestedStructsUsingArrayStride() {
        var layout = new ShaderBindingLayout(java.util.List.of(
                ShaderBindingLayout.Binding.uniformBuffer("nested_array", 0, 2, 48,
                        Set.of(ShaderStage.COMPUTE))));
        assertEquals(48, SpirvDescriptorBindings.validate(nestedStructBufferModule(true), layout)
                .getFirst().bufferSize());
    }

    private static ByteBuffer storageImageModule(int format, int accessDecoration) {
        int decorationWords = accessDecoration == 0 ? 0 : 3;
        ByteBuffer module = ByteBuffer.allocateDirect((33 + decorationWords) * Integer.BYTES)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(5).putInt(0)
                .putInt((4 << 16) | 71).putInt(4).putInt(33).putInt(2)
                .putInt((4 << 16) | 71).putInt(4).putInt(34).putInt(0);
        if (accessDecoration != 0) {
            module.putInt((3 << 16) | 71).putInt(4).putInt(accessDecoration);
        }
        return module
                .putInt((3 << 16) | 22).putInt(1).putInt(32) // OpTypeFloat sampled component
                .putInt((9 << 16) | 25).putInt(2).putInt(1).putInt(1).putInt(0)
                .putInt(0).putInt(0).putInt(2).putInt(format)
                .putInt((4 << 16) | 32).putInt(3).putInt(0).putInt(2)
                .putInt((4 << 16) | 59).putInt(3).putInt(4).putInt(0)
                .flip();
    }

    private static ShaderBindingLayout storageImageLayout(RenderResourceDescriptor.Format format,
            ShaderBindingLayout.Access access) {
        return new ShaderBindingLayout(java.util.List.of(
                ShaderBindingLayout.Binding.storageTexture("output_image", 0, 2, Set.of(format),
                        access, Set.of(ShaderStage.COMPUTE))));
    }

    @Test
    void validatesStorageImageFormatAndWriteOnlyAccess() {
        var descriptors = SpirvDescriptorBindings.validate(storageImageModule(4, 25),
                storageImageLayout(RenderResourceDescriptor.Format.RGBA8, ShaderBindingLayout.Access.WRITE_ONLY));
        assertEquals(SpirvDescriptorBindings.DescriptorKind.STORAGE_IMAGE, descriptors.getFirst().kind());
        assertTrue(descriptors.getFirst().nonReadable());
    }

    @Test
    void rejectsStorageImageFormatMismatch() {
        assertThrows(IllegalArgumentException.class,
                () -> SpirvDescriptorBindings.validate(storageImageModule(2, 25),
                        storageImageLayout(RenderResourceDescriptor.Format.RGBA8,
                                ShaderBindingLayout.Access.WRITE_ONLY)));
    }

    @Test
    void rejectsStorageImageAccessMismatch() {
        assertThrows(IllegalArgumentException.class,
                () -> SpirvDescriptorBindings.validate(storageImageModule(4, 0),
                        storageImageLayout(RenderResourceDescriptor.Format.RGBA8,
                                ShaderBindingLayout.Access.WRITE_ONLY)));
    }

    private static ByteBuffer storageBufferModule(int accessDecoration) {
        int decorationWords = accessDecoration == 0 ? 0 : 3;
        ByteBuffer module = ByteBuffer.allocateDirect((26 + decorationWords) * Integer.BYTES)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(5).putInt(0)
                .putInt((4 << 16) | 71).putInt(4).putInt(33).putInt(2)
                .putInt((4 << 16) | 71).putInt(4).putInt(34).putInt(0);
        if (accessDecoration != 0) {
            module.putInt((3 << 16) | 71).putInt(4).putInt(accessDecoration);
        }
        return module
                .putInt((3 << 16) | 71).putInt(2).putInt(2)
                .putInt((2 << 16) | 30).putInt(2)
                .putInt((4 << 16) | 32).putInt(3).putInt(12).putInt(2)
                .putInt((4 << 16) | 59).putInt(3).putInt(4).putInt(12)
                .flip();
    }

    private static ByteBuffer memberDecoratedStorageBufferModule(int memberDecoration) {
        return ByteBuffer.allocateDirect(64 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(6).putInt(0)
                .putInt((4 << 16) | 71).putInt(4).putInt(33).putInt(2)
                .putInt((4 << 16) | 71).putInt(4).putInt(34).putInt(0)
                .putInt((3 << 16) | 71).putInt(2).putInt(2)
                .putInt((4 << 16) | 72).putInt(2).putInt(0).putInt(memberDecoration)
                .putInt((5 << 16) | 72).putInt(2).putInt(0).putInt(35).putInt(0)
                .putInt((3 << 16) | 22).putInt(1).putInt(32)
                .putInt((3 << 16) | 30).putInt(2).putInt(1)
                .putInt((4 << 16) | 32).putInt(3).putInt(12).putInt(2)
                .putInt((4 << 16) | 59).putInt(3).putInt(4).putInt(12)
                .flip();
    }

    private static ShaderBindingLayout storageBufferLayout(ShaderBindingLayout.Access access) {
        return new ShaderBindingLayout(java.util.List.of(
                ShaderBindingLayout.Binding.storageBuffer("data", 0, 2, 16, access,
                        Set.of(ShaderStage.COMPUTE))));
    }


    @Test
    void reflectsNonWritableDecorationOnStorageBufferMember() {
        var descriptors = SpirvDescriptorBindings.validate(
                memberDecoratedStorageBufferModule(24),
                storageBufferLayout(ShaderBindingLayout.Access.READ_ONLY));
        assertTrue(descriptors.getFirst().nonWritable());
    }

    @Test
    void reflectsNonReadableDecorationOnStorageBufferMember() {
        var descriptors = SpirvDescriptorBindings.validate(
                memberDecoratedStorageBufferModule(25),
                storageBufferLayout(ShaderBindingLayout.Access.WRITE_ONLY));
        assertTrue(descriptors.getFirst().nonReadable());
    }

    private static ByteBuffer nestedMemberAccessModule(boolean partial) {
        ByteBuffer module = ByteBuffer.allocateDirect(96 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(8).putInt(0)
                .putInt((4 << 16) | 71).putInt(4).putInt(33).putInt(2)
                .putInt((4 << 16) | 71).putInt(4).putInt(34).putInt(0)
                .putInt((3 << 16) | 71).putInt(2).putInt(2)
                .putInt((4 << 16) | 72).putInt(6).putInt(0).putInt(24)
                .putInt((5 << 16) | 72).putInt(6).putInt(0).putInt(35).putInt(0)
                .putInt((5 << 16) | 72).putInt(2).putInt(0).putInt(35).putInt(0)
                .putInt((3 << 16) | 22).putInt(1).putInt(32)
                .putInt((3 << 16) | 30).putInt(6).putInt(1);
        if (partial) {
            module.putInt((5 << 16) | 72).putInt(2).putInt(1).putInt(35).putInt(4)
                    .putInt((4 << 16) | 72).putInt(2).putInt(1).putInt(25)
                    .putInt((4 << 16) | 30).putInt(2).putInt(1).putInt(1);
        } else {
            module.putInt((3 << 16) | 30).putInt(2).putInt(6);
        }
        module.putInt((4 << 16) | 32).putInt(3).putInt(12).putInt(2)
                .putInt((4 << 16) | 59).putInt(3).putInt(4).putInt(12)
                .flip();
        return module;
    }

    @Test
    void propagatesAccessRestrictionsFromNestedStructMembers() {
        var descriptor = SpirvDescriptorBindings.validate(nestedMemberAccessModule(false),
                storageBufferLayout(ShaderBindingLayout.Access.READ_ONLY)).getFirst();
        assertTrue(descriptor.nonWritable());
        assertFalse(descriptor.nonReadable());
    }

    @Test
    void permitsReadWriteWhenDifferentMembersHaveOppositeAccessRestrictions() {
        var descriptor = SpirvDescriptorBindings.validate(nestedMemberAccessModule(true),
                storageBufferLayout(ShaderBindingLayout.Access.READ_WRITE)).getFirst();
        assertFalse(descriptor.nonWritable());
        assertFalse(descriptor.nonReadable());
    }

    @Test
    void rejectsMemberAccessDecorationOutsideStructMemberRange() {
        ByteBuffer malformed = ByteBuffer.allocateDirect(64 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(6).putInt(0)
                .putInt((4 << 16) | 72).putInt(2).putInt(1).putInt(24)
                .putInt((3 << 16) | 22).putInt(1).putInt(32)
                .putInt((3 << 16) | 30).putInt(2).putInt(1)
                .flip();
        assertThrows(IllegalArgumentException.class, () -> SpirvDescriptorBindings.inspect(malformed));
    }

    @Test
    void rejectsDuplicateMemberAccessDecoration() {
        ByteBuffer malformed = ByteBuffer.allocateDirect(64 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(6).putInt(0)
                .putInt((4 << 16) | 72).putInt(2).putInt(0).putInt(24)
                .putInt((4 << 16) | 72).putInt(2).putInt(0).putInt(24)
                .putInt((3 << 16) | 22).putInt(1).putInt(32)
                .putInt((3 << 16) | 30).putInt(2).putInt(1)
                .flip();
        assertThrows(IllegalArgumentException.class, () -> SpirvDescriptorBindings.inspect(malformed));
    }

    @Test
    void rejectsContradictoryMemberAccessDecorations() {
        ByteBuffer malformed = ByteBuffer.allocateDirect(64 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(6).putInt(0)
                .putInt((4 << 16) | 72).putInt(2).putInt(0).putInt(24)
                .putInt((4 << 16) | 72).putInt(2).putInt(0).putInt(25)
                .putInt((3 << 16) | 22).putInt(1).putInt(32)
                .putInt((3 << 16) | 30).putInt(2).putInt(1)
                .flip();
        assertThrows(IllegalArgumentException.class, () -> SpirvDescriptorBindings.inspect(malformed));
    }

    @Test
    void validatesStorageBufferReadOnlyDecoration() {
        assertTrue(SpirvDescriptorBindings.validate(storageBufferModule(24),
                storageBufferLayout(ShaderBindingLayout.Access.READ_ONLY)).getFirst().nonWritable());
    }

    @Test
    void validatesStorageBufferWriteOnlyDecoration() {
        assertTrue(SpirvDescriptorBindings.validate(storageBufferModule(25),
                storageBufferLayout(ShaderBindingLayout.Access.WRITE_ONLY)).getFirst().nonReadable());
    }

    @Test
    void rejectsStorageBufferAccessMismatch() {
        assertThrows(IllegalArgumentException.class,
                () -> SpirvDescriptorBindings.validate(storageBufferModule(0),
                        storageBufferLayout(ShaderBindingLayout.Access.READ_ONLY)));
    }

    @Test
    void rejectsOneWayDecorationForReadWriteStorageBuffer() {
        assertThrows(IllegalArgumentException.class,
                () -> SpirvDescriptorBindings.validate(storageBufferModule(24),
                        storageBufferLayout(ShaderBindingLayout.Access.READ_WRITE)));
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

    private static ByteBuffer scalarLayoutModule(int opcode, int width, int signedness) {
        ByteBuffer module = ByteBuffer.allocateDirect(32 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(4).putInt(0);
        if (opcode == 21) {
            module.putInt((4 << 16) | 21).putInt(1).putInt(width).putInt(signedness);
        } else {
            module.putInt((3 << 16) | 22).putInt(1).putInt(width);
        }
        return module.putInt((5 << 16) | 72).putInt(2).putInt(0).putInt(35).putInt(0)
                .putInt((3 << 16) | 30).putInt(2).putInt(1).flip();
    }

    @Test
    void rejectsInvalidIntegerSignedness() {
        assertThrows(IllegalArgumentException.class,
                () -> SpirvBufferLayout.requiredSize(scalarLayoutModule(21, 32, 2), 2, false));
    }

    @Test
    void rejectsUnsupportedFloatingPointWidths() {
        assertThrows(IllegalArgumentException.class,
                () -> SpirvBufferLayout.requiredSize(scalarLayoutModule(22, 8, 0), 2, false));
    }

    @Test
    void rejectsVectorWithNonScalarComponentType() {
        ByteBuffer malformed = ByteBuffer.allocateDirect(32 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(5).putInt(0)
                .putInt((4 << 16) | 22).putInt(1).putInt(32)
                .putInt((4 << 16) | 23).putInt(2).putInt(3).putInt(4)
                .putInt((3 << 16) | 30).putInt(3).putInt(2)
                .putInt((5 << 16) | 72).putInt(3).putInt(0).putInt(35).putInt(0)
                .putInt((2 << 16) | 30).putInt(4)
                .flip();
        assertThrows(IllegalArgumentException.class,
                () -> SpirvBufferLayout.requiredSize(malformed, 3, false));
    }

    @Test
    void rejectsMatrixWithIntegerComponents() {
        ByteBuffer malformed = ByteBuffer.allocateDirect(40 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(6).putInt(0)
                .putInt((4 << 16) | 21).putInt(1).putInt(32).putInt(0)
                .putInt((4 << 16) | 23).putInt(2).putInt(1).putInt(4)
                .putInt((4 << 16) | 24).putInt(3).putInt(2).putInt(4)
                .putInt((3 << 16) | 30).putInt(4).putInt(3)
                .putInt((5 << 16) | 72).putInt(4).putInt(0).putInt(7).putInt(16)
                .putInt((5 << 16) | 72).putInt(4).putInt(0).putInt(35).putInt(0)
                .flip();
        assertThrows(IllegalArgumentException.class,
                () -> SpirvBufferLayout.requiredSize(malformed, 4, false));
    }



    private static ByteBuffer arrayLengthModule(int width, int signedness, long literal) {
        ByteBuffer module = ByteBuffer.allocateDirect(64 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(6).putInt(0)
                .putInt((4 << 16) | 21).putInt(1).putInt(width).putInt(signedness);
        if (width == 64) {
            module.putInt((5 << 16) | 43).putInt(1).putInt(2)
                    .putInt((int) literal).putInt((int) (literal >>> 32));
        } else {
            module.putInt((4 << 16) | 43).putInt(1).putInt(2).putInt((int) literal);
        }
        return module.putInt((3 << 16) | 22).putInt(3).putInt(32)
                .putInt((4 << 16) | 28).putInt(4).putInt(3).putInt(2)
                .putInt((4 << 16) | 71).putInt(4).putInt(6).putInt(4)
                .putInt((5 << 16) | 72).putInt(5).putInt(0).putInt(35).putInt(0)
                .putInt((3 << 16) | 30).putInt(5).putInt(4)
                .flip();
    }

    @Test
    void rejectsNegativeSignedArrayLengthConstants() {
        assertThrows(IllegalArgumentException.class,
                () -> SpirvBufferLayout.requiredSize(arrayLengthModule(32, 1, -1), 5, false));
    }

    @Test
    void rejectsZeroArrayLengthConstants() {
        assertThrows(IllegalArgumentException.class,
                () -> SpirvBufferLayout.requiredSize(arrayLengthModule(32, 0, 0), 5, false));
    }

    @Test
    void rejectsUnsignedArrayLengthsOutsideSupportedRange() {
        assertThrows(IllegalArgumentException.class,
                () -> SpirvBufferLayout.requiredSize(arrayLengthModule(32, 0, 0x80000000L), 5, false));
    }

    @Test
    void rejectsUnsigned64BitArrayLengthsOutsideSupportedRange() {
        assertThrows(IllegalArgumentException.class,
                () -> SpirvBufferLayout.requiredSize(arrayLengthModule(64, 0, Long.MIN_VALUE), 5, false));
    }



    @Test
    void rejectsTrailingPartialWordDuringBufferReflection() {
        ByteBuffer malformed = ByteBuffer.allocate(21).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(1).putInt(0).put((byte) 1);
        malformed.flip();
        assertThrows(IllegalArgumentException.class,
                () -> SpirvBufferLayout.requiredSize(malformed, 1, false));
    }

    @Test
    void rejectsUnsupportedVersionDuringBufferReflection() {
        ByteBuffer malformed = ByteBuffer.allocateDirect(5 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00020000).putInt(0).putInt(1).putInt(0).flip();
        assertThrows(IllegalArgumentException.class,
                () -> SpirvBufferLayout.requiredSize(malformed, 1, false));
    }

    @Test
    void rejectsNonzeroSchemaDuringBufferReflection() {
        ByteBuffer malformed = ByteBuffer.allocateDirect(5 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(1).putInt(1).flip();
        assertThrows(IllegalArgumentException.class,
                () -> SpirvBufferLayout.requiredSize(malformed, 1, false));
    }

    @Test
    void rejectsDuplicateResultIdsAcrossReflectedTypeDeclarations() {
        ByteBuffer module = ByteBuffer.allocateDirect(13 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(4).putInt(0)
                .putInt((4 << 16) | 21).putInt(1).putInt(32).putInt(0)
                .putInt((4 << 16) | 23).putInt(1).putInt(1).putInt(4)
                .flip();
        assertThrows(IllegalArgumentException.class,
                () -> SpirvBufferLayout.requiredSize(module, 1, false));
    }

}
