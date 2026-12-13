package dev.chunkover.shandy.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.ByteOrder;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class EffectParameterSchemaTest {
    private static final EffectParameterSchema VIGNETTE = new EffectParameterSchema(List.of(
            new EffectParameterSchema.Field("strength", 0.0, 1.0)));

    @Test
    void packsScalarIntoAStableSixteenByteSlot() {
        EffectParameterBlock block = VIGNETTE.pack(Effects.vignette(0.375));
        var data = block.data();
        assertEquals(16, block.byteSize());
        assertEquals(1, block.parameterCount());
        org.junit.jupiter.api.Assertions.assertFalse(block.isEmpty());
        assertEquals(ByteOrder.nativeOrder(), data.order());
        assertEquals(0.375f, data.getFloat(0));
    }

    @Test
    void rejectsMissingAndUnknownParameters() {
        assertThrows(IllegalArgumentException.class,
                () -> VIGNETTE.pack(new RenderEffect("shandy:vignette", Map.of())));
        assertThrows(IllegalArgumentException.class,
                () -> VIGNETTE.pack(new RenderEffect("shandy:vignette", Map.of(
                        "strength", 0.5, "extra", 1.0))));
    }

    @Test
    void rejectsOutOfRangeAndFloatOverflow() {
        assertThrows(IllegalArgumentException.class, () -> VIGNETTE.pack(
                new RenderEffect("shandy:vignette", Map.of("strength", 1.1))));
        EffectParameterSchema wide = new EffectParameterSchema(List.of(
                new EffectParameterSchema.Field("value", 0.0, Double.MAX_VALUE)));
        assertThrows(IllegalArgumentException.class, () -> wide.pack(
                new RenderEffect("test:wide", Map.of("value", Double.MAX_VALUE))));
    }

    @Test
    void rejectsDuplicateFieldsAndInvalidRanges() {
        assertThrows(IllegalArgumentException.class, () -> new EffectParameterSchema(List.of(
                new EffectParameterSchema.Field("x", 0, 1),
                new EffectParameterSchema.Field("x", 0, 1))));
        assertThrows(IllegalArgumentException.class,
                () -> new EffectParameterSchema.Field("x", 2, 1));
    }

    @Test
    void returnsIndependentReadOnlyViews() {
        EffectParameterBlock block = VIGNETTE.pack(Effects.vignette(0.5));
        var first = block.data();
        assertThrows(java.nio.ReadOnlyBufferException.class, () -> first.putFloat(0, 0.0f));
        first.position(8);
        assertEquals(0, block.data().position());
        assertEquals(0.5f, block.data().getFloat(0));
    }
}
