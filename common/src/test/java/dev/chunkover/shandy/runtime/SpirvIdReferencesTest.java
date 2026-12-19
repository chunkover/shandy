package dev.chunkover.shandy.runtime;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SpirvIdReferencesTest {
    private static ByteBuffer module(int bound, int... instructions) {
        ByteBuffer code = ByteBuffer.allocateDirect((5 + instructions.length) * Integer.BYTES)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x07230203).putInt(0x00010600).putInt(0).putInt(bound).putInt(0);
        for (int word : instructions) code.putInt(word);
        return code.flip();
    }

    private static int instruction(int count, int opcode) {
        return (count << 16) | opcode;
    }

    @Test
    void acceptsForwardReferencedStructMemberType() {
        ByteBuffer code = module(5,
                instruction(3, 30), 2, 3, // OpTypeStruct %2 %3 (forward reference)
                instruction(3, 22), 3, 32); // OpTypeFloat %3

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsUndefinedVectorComponentType() {
        ByteBuffer code = module(5,
                instruction(4, 23), 2, 4, 4); // OpTypeVector %2 %4 4; %4 is undefined

        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }

    @Test
    void acceptsForwardPointerDeclarationResolvedByPointerType() {
        ByteBuffer code = module(5,
                instruction(3, 39), 3, 12, // OpTypeForwardPointer %3 StorageBuffer
                instruction(3, 22), 2, 32, // OpTypeFloat %2
                instruction(4, 32), 3, 12, 2); // OpTypePointer %3 StorageBuffer %2

        assertDoesNotThrow(() -> SpirvIdReferences.validate(code));
    }

    @Test
    void rejectsOutOfBoundReference() {
        ByteBuffer code = module(4,
                instruction(4, 23), 2, 4, 4); // %4 equals the exclusive id bound

        assertThrows(IllegalArgumentException.class, () -> SpirvIdReferences.validate(code));
    }
}
