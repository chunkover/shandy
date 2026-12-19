package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ComputePipelineDescriptor;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Objects;

/**
 * Performs structural validation of a SPIR-V compute module before native
 * Vulkan object creation.
 *
 * <p>This is deliberately a module validator, not a GLSL compiler or a
 * substitute for Vulkan validation layers. It verifies the binary framing,
 * compute entry point, and literal local workgroup size used by Shandy.</p>
 */
public final class SpirvComputeModule {
    private static final int MAGIC = 0x07230203;
    private static final int OP_ENTRY_POINT = 15;
    private static final int OP_EXECUTION_MODE = 16;
    private static final int OP_EXECUTION_MODE_ID = 331;
    private static final int EXECUTION_MODEL_GL_COMPUTE = 5;
    private static final int EXECUTION_MODE_LOCAL_SIZE = 17;
    private static final int EXECUTION_MODE_LOCAL_SIZE_ID = 38;
    private static final int MAX_SUPPORTED_MINOR_VERSION = 6;

    private SpirvComputeModule() {}

    /**
     * Inspects a SPIR-V module and requires a {@code GLCompute} entry point
     * named {@code main} with a literal {@code LocalSize} execution mode.
     */
    public static Info inspect(ByteBuffer input) {
        Objects.requireNonNull(input, "input");
        ByteBuffer code = input.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        if (code.remaining() < 20 || (code.remaining() & 3) != 0) {
            throw new IllegalArgumentException(
                    "SPIR-V must contain a five-word header and whole 32-bit words");
        }
        int start = code.position();
        int words = code.remaining() / Integer.BYTES;
        if (code.getInt(start) != MAGIC) {
            throw new IllegalArgumentException("Invalid SPIR-V magic number or byte order");
        }

        int version = code.getInt(start + 4);
        int major = (version >>> 16) & 0xff;
        int minor = (version >>> 8) & 0xff;
        if (major != 1 || minor > MAX_SUPPORTED_MINOR_VERSION
                || (version & 0xff00_00ff) != 0) {
            throw new IllegalArgumentException("Unsupported or malformed SPIR-V version word");
        }
        int generator = code.getInt(start + 8);
        int bound = code.getInt(start + 12);
        int schema = code.getInt(start + 16);
        if (bound <= 0) {
            throw new IllegalArgumentException("SPIR-V id bound must be positive");
        }
        if (schema != 0) {
            throw new IllegalArgumentException("SPIR-V reserved schema word must be zero");
        }

        int mainFunction = -1;
        int localX = -1;
        int localY = -1;
        int localZ = -1;
        boolean localSizeFound = false;
        for (int cursor = 5; cursor < words;) {
            int instruction = code.getInt(start + cursor * Integer.BYTES);
            int wordCount = instruction >>> 16;
            int opcode = instruction & 0xffff;
            if (wordCount == 0 || wordCount > words - cursor) {
                throw new IllegalArgumentException(
                        "Malformed SPIR-V instruction at word " + cursor);
            }

            if (opcode == OP_ENTRY_POINT) {
                if (wordCount < 4) {
                    throw new IllegalArgumentException("Malformed OpEntryPoint instruction");
                }
                int model = word(code, start, cursor + 1);
                int function = word(code, start, cursor + 2);
                String name = decodeString(code, start, cursor + 3, wordCount - 3);
                if ("main".equals(name) && model == EXECUTION_MODEL_GL_COMPUTE) {
                    if (mainFunction != -1) {
                        throw new IllegalArgumentException(
                                "SPIR-V module contains multiple GLCompute entry points named main");
                    }
                    mainFunction = function;
                }
            } else if (opcode == OP_EXECUTION_MODE && wordCount >= 3) {
                int mode = word(code, start, cursor + 2);
                if (mode == EXECUTION_MODE_LOCAL_SIZE && wordCount == 6) {
                    int target = word(code, start, cursor + 1);
                    if (target == mainFunction || mainFunction == -1) {
                        // The target is checked again after the complete module
                        // has been scanned, because OpExecutionMode ordering is
                        // not constrained relative to OpEntryPoint.
                        if (localSizeFound) {
                            throw new IllegalArgumentException(
                                    "SPIR-V module contains duplicate LocalSize execution modes");
                        }
                        localX = word(code, start, cursor + 3);
                        localY = word(code, start, cursor + 4);
                        localZ = word(code, start, cursor + 5);
                        localSizeFound = true;
                    }
                }
            } else if (opcode == OP_EXECUTION_MODE_ID && wordCount >= 3
                    && word(code, start, cursor + 2) == EXECUTION_MODE_LOCAL_SIZE_ID) {
                throw new IllegalArgumentException(
                        "LocalSizeId specialization is not supported; use literal LocalSize");
            }
            cursor += wordCount;
        }

        if (mainFunction == -1) {
            throw new IllegalArgumentException(
                    "SPIR-V module has no GLCompute entry point named main");
        }

        // Re-scan execution modes to bind the LocalSize declaration to main.
        int matchingLocalSizeCount = 0;
        localX = localY = localZ = -1;
        for (int cursor = 5; cursor < words;) {
            int instruction = code.getInt(start + cursor * Integer.BYTES);
            int wordCount = instruction >>> 16;
            int opcode = instruction & 0xffff;
            if (opcode == OP_EXECUTION_MODE && wordCount == 6
                    && word(code, start, cursor + 2) == EXECUTION_MODE_LOCAL_SIZE
                    && word(code, start, cursor + 1) == mainFunction) {
                matchingLocalSizeCount++;
                localX = word(code, start, cursor + 3);
                localY = word(code, start, cursor + 4);
                localZ = word(code, start, cursor + 5);
            }
            cursor += wordCount;
        }
        if (matchingLocalSizeCount != 1) {
            throw new IllegalArgumentException(
                    "Expected exactly one literal LocalSize execution mode for main");
        }
        if (localX <= 0 || localY <= 0 || localZ <= 0) {
            throw new IllegalArgumentException("SPIR-V LocalSize dimensions must be positive");
        }

        return new Info(major, minor, generator, bound, mainFunction, localX, localY, localZ);
    }

    /** Inspects a module and checks its workgroup size against the descriptor. */
    public static Info inspect(
            ByteBuffer input,
            ComputePipelineDescriptor.WorkgroupSize expected
    ) {
        Objects.requireNonNull(expected, "expected");
        Info info = inspect(input);
        if (info.localSizeX() != expected.x() || info.localSizeY() != expected.y()
                || info.localSizeZ() != expected.z()) {
            throw new IllegalArgumentException(
                    "SPIR-V LocalSize (" + info.localSizeX() + ", " + info.localSizeY()
                            + ", " + info.localSizeZ() + ") does not match descriptor ("
                            + expected.x() + ", " + expected.y() + ", " + expected.z() + ")");
        }
        return info;
    }

    private static int word(ByteBuffer code, int start, int index) {
        return code.getInt(start + index * Integer.BYTES);
    }

    private static String decodeString(ByteBuffer code, int start, int firstWord, int wordCount) {
        StringBuilder value = new StringBuilder();
        for (int wordIndex = 0; wordIndex < wordCount; wordIndex++) {
            int current = word(code, start, firstWord + wordIndex);
            for (int byteIndex = 0; byteIndex < Integer.BYTES; byteIndex++) {
                int character = (current >>> (byteIndex * Byte.SIZE)) & 0xff;
                if (character == 0) return value.toString();
                value.append((char) character);
            }
        }
        throw new IllegalArgumentException("SPIR-V OpEntryPoint name is not null-terminated");
    }

    public record Info(
            int versionMajor,
            int versionMinor,
            int generator,
            int idBound,
            int entryPointId,
            int localSizeX,
            int localSizeY,
            int localSizeZ
    ) {
        public Info {
            if (versionMajor != 1 || versionMinor < 0 || idBound <= 0 || entryPointId <= 0
                    || localSizeX <= 0 || localSizeY <= 0 || localSizeZ <= 0) {
                throw new IllegalArgumentException("Invalid SPIR-V compute module metadata");
            }
        }

        public ComputePipelineDescriptor.WorkgroupSize workgroupSize() {
            return new ComputePipelineDescriptor.WorkgroupSize(localSizeX, localSizeY, localSizeZ);
        }
    }
}
