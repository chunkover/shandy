package dev.chunkover.shandy.runtime;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SpirvDeclarationIdsTest {
    @Test
    void doesNotTreatDecorationOperandsAsResultIds() {
        ByteBuffer module = ByteBuffer.allocateDirect(13 * Integer.BYTES)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(5).putInt(0)
                .putInt((4 << 16) | 21).putInt(2).putInt(32).putInt(0) // OpTypeInt %2
                // OpDecorate %2 Binding 2: the final literal equals an existing id,
                // but OpDecorate has no result id.
                .putInt((4 << 16) | 71).putInt(2).putInt(33).putInt(2)
                .flip();

        assertDoesNotThrow(() -> SpirvDeclarationIds.validate(module));
    }

    @Test
    void rejectsDuplicateResultIdForOddTypedResultOpcode() {
        ByteBuffer module = ByteBuffer.allocateDirect(20 * Integer.BYTES)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(6).putInt(0)
                .putInt((4 << 16) | 21).putInt(2).putInt(32).putInt(0) // OpTypeInt %2
                .putInt((4 << 16) | 32).putInt(3).putInt(2).putInt(2) // OpTypePointer %3
                .putInt((4 << 16) | 59).putInt(3).putInt(4).putInt(2) // OpVariable %4
                .putInt((3 << 16) | 22).putInt(4).putInt(32) // OpTypeFloat %4
                .flip();

        assertThrows(IllegalArgumentException.class, () -> SpirvDeclarationIds.validate(module));
    }
}
