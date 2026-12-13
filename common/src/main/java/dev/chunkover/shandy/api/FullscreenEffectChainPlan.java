package dev.chunkover.shandy.api;

import java.util.List;
import java.util.Objects;

/**
 * CPU-only execution description for an ordered fullscreen effect chain.
 *
 * <p>Each pass reads either the original scene or the output of the preceding
 * pass, and writes to the other ping-pong buffer. The input and output of one
 * pass can therefore never alias. This plan does not allocate GPU resources
 * or imply that a loader adapter can execute chains yet.</p>
 */
public record FullscreenEffectChainPlan(
        RenderSource source,
        List<Pass> passes,
        ShaderResourceId compositeProgram,
        RenderTarget target,
        Buffer finalBuffer
) {
    public FullscreenEffectChainPlan {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(passes, "passes");
        Objects.requireNonNull(compositeProgram, "compositeProgram");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(finalBuffer, "finalBuffer");
        passes = List.copyOf(passes);
        if (passes.isEmpty()) {
            throw new IllegalArgumentException("A fullscreen effect chain must contain at least one pass");
        }
        if (passes.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Fullscreen passes must not contain null");
        }

        Input expectedInput = Input.SCENE;
        for (int index = 0; index < passes.size(); index++) {
            Pass pass = passes.get(index);
            if (pass.input() != expectedInput) {
                throw new IllegalArgumentException(
                        "Pass " + index + " must read the previous pass output " + expectedInput);
            }
            expectedInput = pass.output() == Buffer.A ? Input.BUFFER_A : Input.BUFFER_B;
        }
        Buffer expectedFinal = expectedInput == Input.BUFFER_A ? Buffer.A : Buffer.B;
        if (finalBuffer != expectedFinal) {
            throw new IllegalArgumentException("finalBuffer must match the last pass output");
        }
    }

    /** The two distinct Shandy-owned intermediate resources. */
    public enum Buffer {
        A,
        B
    }

    /** The resource sampled by one effect pass. */
    public enum Input {
        SCENE,
        BUFFER_A,
        BUFFER_B
    }

    /** One resolved effect and its non-aliasing input/output assignment. */
    public record Pass(EffectPlan.ResolvedEffect effect, Input input, Buffer output) {
        public Pass {
            Objects.requireNonNull(effect, "effect");
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(output, "output");
            if ((input == Input.BUFFER_A && output == Buffer.A)
                    || (input == Input.BUFFER_B && output == Buffer.B)) {
                throw new IllegalArgumentException("A fullscreen pass cannot sample from its output buffer");
            }
        }
    }
}
