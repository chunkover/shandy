package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ComputePipelineDescriptor;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.jupiter.api.Assertions.*;

class SpirvComputeModuleTest {
    private static ByteBuffer module() {
        // Minimal valid module framing for a compute entry point named main.
        // OpExecutionMode intentionally precedes OpEntryPoint: SPIR-V does not
        // impose a relative ordering between these declarations.
        return ByteBuffer.allocateDirect(11 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203)
                .putInt(0x00010600)
                .putInt(0)
                .putInt(2)
                .putInt(0)
                .putInt((6 << 16) | 16) // OpExecutionMode, LocalSize
                .putInt(1)
                .putInt(17)
                .putInt(8)
                .putInt(4)
                .putInt(2)
                .flip();
    }

    @Test
    void inspectsComputeEntryPointAndLiteralLocalSize() {
        ByteBuffer code = ByteBuffer.allocateDirect(16 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(2).putInt(0)
                .putInt((6 << 16) | 16).putInt(1).putInt(17).putInt(8).putInt(4).putInt(2)
                .putInt((5 << 16) | 15).putInt(5).putInt(1).putInt(0x6e69616d).putInt(0)
                .flip();

        var info = SpirvComputeModule.inspect(code);
        assertEquals(1, info.versionMajor());
        assertEquals(6, info.versionMinor());
        assertEquals(1, info.entryPointId());
        assertEquals(new ComputePipelineDescriptor.WorkgroupSize(8, 4, 2), info.workgroupSize());
        assertEquals(0, code.position(), "inspection must not mutate the caller buffer position");
    }

    @Test
    void rejectsDescriptorWorkgroupMismatch() {
        ByteBuffer code = ByteBuffer.allocateDirect(13 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(2).putInt(0)
                .putInt((6 << 16) | 16).putInt(1).putInt(17).putInt(8).putInt(4).putInt(2)
                .putInt((5 << 16) | 15).putInt(5).putInt(1).putInt(0x6e69616d).putInt(0)
                .flip();

        assertThrows(IllegalArgumentException.class, () -> SpirvComputeModule.inspect(
                code, new ComputePipelineDescriptor.WorkgroupSize(8, 4, 1)));
    }

    @Test
    void rejectsMalformedInstructionWordCount() {
        ByteBuffer code = ByteBuffer.allocateDirect(6 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(2).putInt(0)
                .putInt(15) // OpEntryPoint with a zero word count
                .flip();

        assertThrows(IllegalArgumentException.class, () -> SpirvComputeModule.inspect(code));
    }

    @Test
    void rejectsModuleWithoutComputeMainEntryPoint() {
        ByteBuffer code = ByteBuffer.allocateDirect(10 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(2).putInt(0)
                .putInt((5 << 16) | 15).putInt(0).putInt(1).putInt(0x6e69616d).putInt(0)
                .flip();

        assertThrows(IllegalArgumentException.class, () -> SpirvComputeModule.inspect(code));
    }

    @Test
    void rejectsSpecializationBasedLocalSize() {
        ByteBuffer code = ByteBuffer.allocateDirect(14 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(2).putInt(0)
                .putInt((4 << 16) | 331).putInt(1).putInt(38).putInt(3)
                .putInt((5 << 16) | 15).putInt(5).putInt(1).putInt(0x6e69616d).putInt(0)
                .flip();

        assertThrows(IllegalArgumentException.class, () -> SpirvComputeModule.inspect(code));
    }
}
