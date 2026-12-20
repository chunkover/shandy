package dev.chunkover.shandy.runtime;

/**
 * Generated operand-enumerant metadata from Khronos SPIR-V 1.6 revision 9.
 *
 * <p>Source: KhronosGroup/SPIRV-Headers
 * include/spirv/unified1/spirv.core.grammar.json
 * (grammar blob 28874b382c50b4807fcc839be4dab41432bb7efa). Regenerate with
 * tools/generate_spirv_operand_grammar.py.</p>
 */
final class SpirvOperandGrammarData {
    private SpirvOperandGrammarData() {}

    /**
     * Returns the parameter operand kinds for an enumerant, or null when the
     * value is not present in the pinned core grammar.
     */
    static String[] parameters(String kind, int value) {
        return switch (kind) {
            case "ExecutionMode" -> switch (value) {
                case 0 -> new String[] { "LiteralInteger" };
                case 1 -> new String[0];
                case 2 -> new String[0];
                case 3 -> new String[0];
                case 4 -> new String[0];
                case 5 -> new String[0];
                case 6 -> new String[0];
                case 7 -> new String[0];
                case 8 -> new String[0];
                case 9 -> new String[0];
                case 10 -> new String[0];
                case 11 -> new String[0];
                case 12 -> new String[0];
                case 14 -> new String[0];
                case 15 -> new String[0];
                case 16 -> new String[0];
                case 17 -> new String[] { "LiteralInteger", "LiteralInteger", "LiteralInteger" };
                case 18 -> new String[] { "LiteralInteger", "LiteralInteger", "LiteralInteger" };
                case 19 -> new String[0];
                case 20 -> new String[0];
                case 21 -> new String[0];
                case 22 -> new String[0];
                case 23 -> new String[0];
                case 24 -> new String[0];
                case 25 -> new String[0];
                case 26 -> new String[] { "LiteralInteger" };
                case 27 -> new String[0];
                case 28 -> new String[0];
                case 29 -> new String[0];
                case 30 -> new String[] { "LiteralInteger" };
                case 31 -> new String[0];
                case 33 -> new String[0];
                case 34 -> new String[0];
                case 35 -> new String[] { "LiteralInteger" };
                case 36 -> new String[] { "LiteralInteger" };
                case 37 -> new String[] { "IdRef" };
                case 38 -> new String[] { "IdRef", "IdRef", "IdRef" };
                case 39 -> new String[] { "IdRef", "IdRef", "IdRef" };
                case 4169 -> new String[0];
                case 4170 -> new String[0];
                case 4171 -> new String[0];
                case 4421 -> new String[0];
                case 4446 -> new String[0];
                case 4459 -> new String[] { "LiteralInteger" };
                case 4460 -> new String[] { "LiteralInteger" };
                case 4461 -> new String[] { "LiteralInteger" };
                case 4462 -> new String[] { "LiteralInteger" };
                case 4463 -> new String[] { "LiteralInteger" };
                case 4489 -> new String[0];
                case 4490 -> new String[] { "LiteralInteger", "LiteralInteger", "LiteralInteger" };
                case 4507 -> new String[0];
                case 4508 -> new String[0];
                case 5017 -> new String[0];
                case 5027 -> new String[0];
                case 5069 -> new String[0];
                case 5070 -> new String[] { "IdRef" };
                case 5071 -> new String[] { "IdRef" };
                case 5072 -> new String[] { "IdRef", "IdRef", "IdRef" };
                case 5073 -> new String[] { "IdRef" };
                case 5077 -> new String[] { "IdRef", "IdRef", "IdRef" };
                case 5079 -> new String[0];
                case 5080 -> new String[0];
                case 5081 -> new String[0];
                case 5082 -> new String[0];
                case 5083 -> new String[0];
                case 5084 -> new String[0];
                case 5088 -> new String[0];
                case 5089 -> new String[0];
                case 5102 -> new String[] { "IdRef", "IdRef" };
                case 5157 -> new String[0];
                case 5269 -> new String[0];
                case 5270 -> new String[] { "LiteralInteger" };
                case 5289 -> new String[0];
                case 5290 -> new String[0];
                case 5298 -> new String[0];
                case 5366 -> new String[0];
                case 5367 -> new String[0];
                case 5368 -> new String[0];
                case 5369 -> new String[0];
                case 5370 -> new String[0];
                case 5371 -> new String[0];
                case 5427 -> new String[0];
                case 5452 -> new String[0];
                case 5618 -> new String[] { "LiteralInteger" };
                case 5620 -> new String[] { "LiteralInteger" };
                case 5621 -> new String[] { "LiteralInteger" };
                case 5622 -> new String[] { "LiteralInteger" };
                case 5623 -> new String[] { "LiteralInteger" };
                case 5893 -> new String[] { "LiteralInteger", "LiteralInteger", "LiteralInteger" };
                case 5894 -> new String[] { "LiteralInteger" };
                case 5895 -> new String[0];
                case 5896 -> new String[] { "LiteralInteger" };
                case 5903 -> new String[] { "LiteralInteger" };
                case 6023 -> new String[0];
                case 6028 -> new String[] { "IdRef", "IdRef" };
                case 6031 -> new String[] { "IdRef" };
                case 6154 -> new String[] { "LiteralInteger" };
                case 6160 -> new String[] { "LiteralInteger" };
                case 6417 -> new String[] { "LiteralInteger" };
                case 6461 -> new String[] { "LiteralInteger" };
                case 6462 -> new String[] { "IdRef" };
                case 6463 -> new String[] { "NamedMaximumNumberOfRegisters" };
                default -> null;
            };
            case "ExecutionModel" -> switch (value) {
                case 0 -> new String[0];
                case 1 -> new String[0];
                case 2 -> new String[0];
                case 3 -> new String[0];
                case 4 -> new String[0];
                case 5 -> new String[0];
                case 6 -> new String[0];
                case 5267 -> new String[0];
                case 5268 -> new String[0];
                case 5313 -> new String[0];
                case 5314 -> new String[0];
                case 5315 -> new String[0];
                case 5316 -> new String[0];
                case 5317 -> new String[0];
                case 5318 -> new String[0];
                case 5364 -> new String[0];
                case 5365 -> new String[0];
                default -> null;
            };
            case "NamedMaximumNumberOfRegisters" -> switch (value) {
                case 0 -> new String[0];
                default -> null;
            };
            default -> null;
        };
    }
}
