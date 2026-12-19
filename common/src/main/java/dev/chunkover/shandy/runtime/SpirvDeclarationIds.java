package dev.chunkover.shandy.runtime;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashSet;
import java.util.Set;

/**
 * Checks result-id uniqueness for core SPIR-V instructions using the
 * Khronos SPIR-V 1.6 revision 9 machine-readable core grammar.
 *
 * <p>The compact opcode table records the word offset of the result id for
 * every core instruction whose grammar declares an {@code IdResult}. It is
 * deliberately not a complete SPIR-V validator: operand kinds, instruction
 * semantics, extension instruction sets, and full grammar validation are
 * handled elsewhere or remain outside this check.</p>
 *
 * <p>Table source:
 * {@code KhronosGroup/SPIRV-Headers/include/spirv/unified1/spirv.core.grammar.json}
 * (SPIR-V 1.6, revision 9).</p>
 */
final class SpirvDeclarationIds {
    // Each entry is (opcode << 2) | result-word-index. The index is 1 for
    // instructions without IdResultType and 2 for typed-result instructions.
    private static final int[] CORE_RESULT_ID_INSTRUCTIONS = {

            0x6,             0x1d,             0x2d,             0x32,             0x4d,             0x51,             0x55,             0x59,
            0x5d,             0x61,             0x65,             0x69,             0x6d,             0x71,             0x75,             0x79,
            0x7d,             0x81,             0x85,             0x89,             0x8d,             0x91,             0x95,             0x99,
            0xa6,             0xaa,             0xae,             0xb2,             0xb6,             0xba,             0xc2,             0xc6,
            0xca,             0xce,             0xd2,             0xda,             0xde,             0xe6,             0xee,             0xf2,
            0xf6,             0x106,             0x10a,             0x10e,             0x112,             0x116,             0x11a,             0x125,
            0x136,             0x13a,             0x13e,             0x142,             0x146,             0x14a,             0x14e,             0x152,
            0x15a,             0x15e,             0x162,             0x166,             0x16a,             0x16e,             0x172,             0x176,
            0x17a,             0x17e,             0x182,             0x186,             0x18a,             0x192,             0x196,             0x19a,
            0x19e,             0x1a2,             0x1a6,             0x1aa,             0x1ae,             0x1b6,             0x1ba,             0x1be,
            0x1c2,             0x1c6,             0x1ca,             0x1ce,             0x1d2,             0x1d6,             0x1da,             0x1de,
            0x1e2,             0x1e6,             0x1ea,             0x1ee,             0x1f2,             0x1fa,             0x1fe,             0x202,
            0x206,             0x20a,             0x20e,             0x212,             0x216,             0x21a,             0x21e,             0x222,
            0x226,             0x22a,             0x22e,             0x232,             0x236,             0x23a,             0x23e,             0x242,
            0x246,             0x24a,             0x24e,             0x252,             0x256,             0x25a,             0x25e,             0x262,
            0x26a,             0x26e,             0x272,             0x276,             0x27a,             0x27e,             0x282,             0x286,
            0x28a,             0x28e,             0x292,             0x296,             0x29a,             0x29e,             0x2a2,             0x2a6,
            0x2aa,             0x2ae,             0x2b2,             0x2b6,             0x2ba,             0x2be,             0x2c2,             0x2c6,
            0x2ca,             0x2ce,             0x2d2,             0x2d6,             0x2da,             0x2de,             0x2e2,             0x2e6,
            0x2ea,             0x2ee,             0x2f2,             0x2f6,             0x2fa,             0x2fe,             0x30a,             0x30e,
            0x312,             0x316,             0x31a,             0x31e,             0x322,             0x326,             0x32a,             0x32e,
            0x332,             0x336,             0x33e,             0x342,             0x346,             0x34a,             0x34e,             0x352,
            0x356,             0x35a,             0x35e,             0x38e,             0x396,             0x39a,             0x39e,             0x3a2,
            0x3a6,             0x3aa,             0x3ae,             0x3b2,             0x3b6,             0x3ba,             0x3be,             0x3c2,
            0x3c6,             0x3ca,             0x3d6,             0x3e1,             0x40e,             0x416,             0x41a,             0x41e,
            0x422,             0x426,             0x42a,             0x42e,             0x432,             0x436,             0x43a,             0x43e,
            0x44a,             0x44e,             0x452,             0x456,             0x45a,             0x45e,             0x46a,             0x46e,
            0x472,             0x476,             0x47a,             0x48e,             0x492,             0x496,             0x49a,             0x49e,
            0x4a2,             0x4ae,             0x4b2,             0x4be,             0x4c2,             0x4c6,             0x4ca,             0x4ce,
            0x4d2,             0x4d6,             0x4da,             0x4de,             0x4e2,             0x4e6,             0x4ea,             0x4ee,
            0x4f2,             0x4fa,             0x502,             0x506,             0x509,             0x50e,             0x512,             0x516,
            0x51a,             0x51d,             0x522,             0x536,             0x53a,             0x53e,             0x542,             0x546,
            0x54a,             0x54e,             0x552,             0x556,             0x55a,             0x55e,             0x562,             0x566,
            0x56a,             0x56e,             0x572,             0x576,             0x57a,             0x57e,             0x582,             0x586,
            0x58a,             0x58e,             0x592,             0x596,             0x59a,             0x59e,             0x5a2,             0x5a6,
            0x5aa,             0x5ae,             0x5b2,             0x5b6,             0x5ba,             0x642,             0x646,             0x64a,
            0x64e,             0x4102,             0x4106,             0x410a,             0x410d,             0x4112,             0x411a,             0x4156,
            0x415e,             0x4162,             0x4179,             0x418e,             0x4505,             0x450a,             0x450e,             0x4512,
            0x4516,             0x451a,             0x451e,             0x4522,             0x4526,             0x452e,             0x4532,             0x4536,
            0x453a,             0x453e,             0x4542,             0x4546,             0x454a,             0x457e,             0x458a,             0x458e,
            0x4592,             0x4596,             0x459a,             0x459e,             0x45a1,             0x45a6,             0x45ae,             0x45b2,
            0x45b6,             0x45ba,             0x45be,             0x45e1,             0x45f6,             0x45fe,             0x4602,             0x4606,
            0x460a,             0x460e,             0x4646,             0x4652,             0x4656,             0x465a,             0x465e,             0x4666,
            0x46e6,             0x46f2,             0x46f6,             0x46fa,             0x4706,             0x4e22,             0x4e26,             0x4e2a,
            0x4e2e,             0x4e32,             0x4e36,             0x4e3a,             0x4e3e,             0x4e4e,             0x4e52,             0x4f02,
            0x4f4a,             0x4f51,             0x4f5a,             0x4f8a,             0x4fb6,             0x4fbd,             0x4fc1,             0x4fda,
            0x4fde,             0x4fed,             0x4ffe,             0x501a,             0x5026,             0x506e,             0x5072,             0x509a,
            0x509e,             0x5126,             0x512a,             0x512e,             0x5132,             0x5136,             0x513a,             0x513e,
            0x5142,             0x5146,             0x5212,             0x5216,             0x521a,             0x521e,             0x5226,             0x522a,
            0x5246,             0x524e,             0x5252,             0x5256,             0x525a,             0x525e,             0x5262,             0x5266,
            0x526a,             0x526e,             0x5272,             0x5276,             0x527a,             0x5285,             0x528e,             0x52a1,
            0x52a6,             0x52b2,             0x52b6,             0x52c2,             0x52d2,             0x52d6,             0x52da,             0x52ee,
            0x52f2,             0x5305,             0x5322,             0x532a,             0x532e,             0x5332,             0x5336,             0x533a,
            0x533e,             0x5342,             0x5346,             0x534a,             0x534e,             0x5352,             0x5356,             0x535a,
            0x5372,             0x5375,             0x5386,             0x538a,             0x538e,             0x5392,             0x5396,             0x539a,
            0x539e,             0x53a2,             0x53b9,             0x53be,             0x53c6,             0x53ca,             0x53ce,             0x53da,
            0x53de,             0x53e6,             0x53e9,             0x53ed,             0x53f2,             0x53f6,             0x53fa,             0x53fe,
            0x5402,             0x5406,             0x540a,             0x540e,             0x5416,             0x541a,             0x5422,             0x542d,
            0x543a,             0x543e,             0x5442,             0x5446,             0x544a,             0x544e,             0x5452,             0x545a,
            0x54ce,             0x54d2,             0x54d6,             0x54da,             0x54de,             0x54e2,             0x54e6,             0x54ea,
            0x54ee,             0x54f2,             0x54f6,             0x54fa,             0x54fe,             0x552a,             0x552e,             0x5532,
            0x5536,             0x570e,             0x5712,             0x5716,             0x571a,             0x571e,             0x5726,             0x5732,
            0x5746,             0x574a,             0x574e,             0x5752,             0x5756,             0x575a,             0x575e,             0x5762,
            0x5766,             0x576a,             0x576e,             0x5772,             0x5776,             0x577a,             0x5782,             0x5786,
            0x57a5,             0x57aa,             0x57ae,             0x57ba,             0x57be,             0x57fe,             0x590e,             0x5911,
            0x5915,             0x5919,             0x591d,             0x5921,             0x5925,             0x5929,             0x592d,             0x5931,
            0x5935,             0x5939,             0x593d,             0x5941,             0x5946,             0x594a,             0x594e,             0x5952,
            0x5956,             0x595a,             0x595e,             0x5962,             0x5966,             0x596a,             0x596e,             0x5972,
            0x5976,             0x597a,             0x597e,             0x5982,             0x5986,             0x598a,             0x598e,             0x5992,
            0x5996,             0x599a,             0x599e,             0x59a2,             0x59a6,             0x59aa,             0x59ae,             0x59b2,
            0x59b6,             0x59ba,             0x59be,             0x59c2,             0x59c6,             0x59ca,             0x59ce,             0x59d2,
            0x59d6,             0x59da,             0x59de,             0x59e2,             0x59e6,             0x59ea,             0x59ee,             0x59f2,
            0x59f6,             0x59fa,             0x59fe,             0x5a02,             0x5a06,             0x5a0a,             0x5a0e,             0x5a12,
            0x5a16,             0x5a1a,             0x5a1e,             0x5a22,             0x5a26,             0x5a2a,             0x5a2e,             0x5a32,
            0x5a36,             0x5a3a,             0x5a3e,             0x5a42,             0x5a46,             0x5a4a,             0x5a4e,             0x5a52,
            0x5a56,             0x5a5a,             0x5a5e,             0x5a62,             0x5a66,             0x5a6a,             0x5a6e,             0x5a72,
            0x5a76,             0x5a7a,             0x5a7e,             0x5a82,             0x5a86,             0x5a8a,             0x5a8e,             0x5a92,
            0x5a96,             0x5a9a,             0x5a9e,             0x5aa2,             0x5aa6,             0x5aaa,             0x5aae,             0x5ab2,
            0x5ab6,             0x5aba,             0x5abe,             0x5ac2,             0x5ac6,             0x5aca,             0x5ace,             0x5ad2,
            0x5ad6,             0x5ada,             0x5ade,             0x5ae2,             0x5aea,             0x5aee,             0x5b42,             0x5b46,
            0x5b4a,             0x5b4e,             0x5b5a,             0x5b5e,             0x5b62,             0x5b66,             0x5b6a,             0x5b6e,
            0x5b72,             0x5b76,             0x5b7a,             0x5b7e,             0x5b82,             0x5b86,             0x5b8a,             0x5b8e,
            0x5b92,             0x5b96,             0x5b9a,             0x5b9e,             0x5ba2,             0x5ba6,             0x5baa,             0x5bae,
            0x5bb2,             0x5bb6,             0x5bba,             0x5bbe,             0x5bc2,             0x5bc6,             0x5bca,             0x5bce,
            0x5bd2,             0x5bd6,             0x5bda,             0x5bde,             0x5be2,             0x5be6,             0x5bea,             0x5c5d,
            0x5c61,             0x5c65,             0x5c8e,             0x5c92,             0x5c96,             0x5c9a,             0x5c9e,             0x5ca2,
            0x5ca6,             0x5caa,             0x5cae,             0x5cb2,             0x5cb6,             0x5cba,             0x5cca,             0x5cf6,
            0x5e02,             0x5e06,             0x5e0a,             0x5e0e,             0x5e12,             0x5e16,             0x5e1a,             0x5e1e,
            0x5e22,             0x5e26,             0x5e2a,             0x5e2e,             0x5e32,             0x5e36,             0x5e3a,             0x5e3e,
            0x5e42,             0x5e4e,             0x5f19,             0x5f92,             0x5f96,             0x6006,             0x604e,             0x6056,
            0x60dd,             0x6102,             0x6126,             0x612e,             0x6176,             0x618a,             0x6192,             0x61ae,
            0x61b2,             0x61b6,             0x61ba,             0x61ca,             0x6406,             0x640a,             0x640e,             0x6412,
            0x6416,             0x641a,             0x641e,             0x6422,             0x6462,             0x646a,             0x6472,             0x6606,
            0x660a,             0x660e,             0x6c12,             0x6c16,             0x6c1a
    };

    private SpirvDeclarationIds() {}

    static void validate(ByteBuffer input) {
        ByteBuffer code = input.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        int start = code.position();
        int words = code.remaining() / Integer.BYTES;
        int bound = code.getInt(start + 3 * Integer.BYTES);
        Set<Integer> resultIds = new HashSet<>();

        for (int cursor = 5; cursor < words;) {
            int header = code.getInt(start + cursor * Integer.BYTES);
            int wordCount = header >>> 16;
            int opcode = header & 0xffff;
            if (wordCount == 0 || wordCount > words - cursor) {
                throw new IllegalArgumentException(
                        "Malformed SPIR-V instruction at word " + cursor);
            }

            int resultWordIndex = resultWordIndex(opcode);
            if (resultWordIndex != 0) {
                if (wordCount <= resultWordIndex) {
                    throw new IllegalArgumentException(
                            "Malformed SPIR-V result-producing instruction opcode " + opcode);
                }
                define(code.getInt(start + (cursor + resultWordIndex) * Integer.BYTES),
                        bound, resultIds, opcode);
            }
            cursor += wordCount;
        }
    }

    private static int resultWordIndex(int opcode) {
        int typed = (opcode << 2) | 2;
        int index = java.util.Arrays.binarySearch(CORE_RESULT_ID_INSTRUCTIONS, typed);
        if (index >= 0) {
            return 2;
        }
        int untyped = (opcode << 2) | 1;
        index = java.util.Arrays.binarySearch(CORE_RESULT_ID_INSTRUCTIONS, untyped);
        return index >= 0 ? 1 : 0;
    }

    private static void define(int id, int bound, Set<Integer> resultIds, int opcode) {
        if (id <= 0 || id >= bound) {
            throw new IllegalArgumentException(
                    "SPIR-V result id for opcode " + opcode + " exceeds id bound");
        }
        if (!resultIds.add(id)) {
            throw new IllegalArgumentException("Duplicate SPIR-V result id " + id
                    + " among core result-producing instructions");
        }
    }
}
