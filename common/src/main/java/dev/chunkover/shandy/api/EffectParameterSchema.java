package dev.chunkover.shandy.api;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Validates and packs an effect's numeric parameters into a deterministic
 * std140-compatible uniform block.
 *
 * <p>Each scalar occupies one 16-byte slot. This deliberately favors a stable,
 * simple ABI over compact packing; shader-side declarations must use matching
 * 16-byte scalar slots (for example, a block containing a vec4 whose x
 * component carries the value).</p>
 */
public final class EffectParameterSchema {
    private static final int SLOT_BYTES = 16;

    private final List<Field> fields;
    private final int byteSize;

    public EffectParameterSchema(List<Field> fields) {
        Objects.requireNonNull(fields, "fields");
        this.fields = List.copyOf(fields);
        Set<String> names = new HashSet<>();
        for (Field field : this.fields) {
            Objects.requireNonNull(field, "field");
            if (!names.add(field.name())) {
                throw new IllegalArgumentException("Duplicate effect parameter: " + field.name());
            }
        }
        this.byteSize = Math.max(SLOT_BYTES, this.fields.size() * SLOT_BYTES);
    }

    public static EffectParameterSchema empty() {
        return new EffectParameterSchema(List.of());
    }

    public List<Field> fields() {
        return fields;
    }

    public int byteSize() {
        return byteSize;
    }

    /** Validates the exact parameter set and returns a read-only packed block. */
    public EffectParameterBlock pack(RenderEffect effect) {
        Objects.requireNonNull(effect, "effect");
        Map<String, Double> values = effect.parameters();
        Set<String> expected = new HashSet<>();
        for (Field field : fields) {
            expected.add(field.name());
        }
        if (!values.keySet().equals(expected)) {
            Set<String> missing = new HashSet<>(expected);
            missing.removeAll(values.keySet());
            Set<String> unknown = new HashSet<>(values.keySet());
            unknown.removeAll(expected);
            throw new IllegalArgumentException(
                    "Invalid parameters for " + effect.id() + "; missing=" + missing + ", unknown=" + unknown);
        }

        ByteBuffer buffer = ByteBuffer.allocateDirect(byteSize).order(ByteOrder.nativeOrder());
        for (int i = 0; i < fields.size(); i++) {
            Field field = fields.get(i);
            double value = values.get(field.name());
            if (value < field.minimum() || value > field.maximum()) {
                throw new IllegalArgumentException("Parameter " + field.name() + " must be in ["
                        + field.minimum() + ", " + field.maximum() + "]");
            }
            float packed = (float) value;
            if (!Float.isFinite(packed)) {
                throw new IllegalArgumentException("Parameter " + field.name() + " exceeds float range");
            }
            buffer.putFloat(i * SLOT_BYTES, packed);
        }
        buffer.position(0);
        return new EffectParameterBlock(buffer, fields.size());
    }

    /** One scalar field and its inclusive accepted range. */
    public record Field(String name, double minimum, double maximum) {
        public Field {
            Objects.requireNonNull(name, "name");
            if (name.isBlank()) {
                throw new IllegalArgumentException("Parameter name must not be blank");
            }
            if (!Double.isFinite(minimum) || !Double.isFinite(maximum) || minimum > maximum) {
                throw new IllegalArgumentException("Parameter range must be finite and ordered");
            }
        }
    }
}
