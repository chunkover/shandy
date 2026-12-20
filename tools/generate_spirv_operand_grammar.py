#!/usr/bin/env python3
"""Generate Shandy's focused SPIR-V operand-enumerant metadata.

Usage:
    python tools/generate_spirv_operand_grammar.py \
        path/to/spirv.core.grammar.json \
        common/src/main/java/dev/chunkover/shandy/runtime/SpirvOperandGrammarData.java

The input is the Khronos SPIR-V core machine-readable grammar. The generated
class deliberately includes only the enum kinds currently consumed by
SpirvOperandGrammar; extend ENUM_KINDS as parser coverage grows.
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

ENUM_KINDS = (
    "ExecutionMode",
    "ExecutionModel",
    "NamedMaximumNumberOfRegisters",
)
PACKAGE = "dev.chunkover.shandy.runtime"


def java_string_array(parameters: list[dict[str, str]]) -> str:
    if not parameters:
        return "new String[0]"
    values = ", ".join(json.dumps(parameter["kind"]) for parameter in parameters)
    return f"new String[] {{ {values} }}"


def generate(grammar_path: Path) -> str:
    grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
    if (grammar.get("major_version"), grammar.get("minor_version"), grammar.get("revision")) != (1, 6, 9):
        raise SystemExit("Expected the pinned Khronos SPIR-V 1.6 revision 9 grammar")

    operand_kinds = {operand["kind"]: operand for operand in grammar["operand_kinds"]}
    output = [
        f"package {PACKAGE};",
        "",
        "/**",
        " * Generated operand-enumerant metadata from Khronos SPIR-V 1.6 revision 9.",
        " *",
        " * <p>Source: KhronosGroup/SPIRV-Headers",
        " * include/spirv/unified1/spirv.core.grammar.json.",
        " * Regenerate with tools/generate_spirv_operand_grammar.py.</p>",
        " */",
        "final class SpirvOperandGrammarData {",
        "    private SpirvOperandGrammarData() {}",
        "",
        "    /** Returns parameters for an enumerant, or null for an unknown value. */",
        "    static String[] parameters(String kind, int value) {",
        "        return switch (kind) {",
    ]

    for kind in ENUM_KINDS:
        definition = operand_kinds.get(kind)
        if definition is None or definition.get("category") not in ("ValueEnum", "BitEnum"):
            raise SystemExit(f"Missing expected enum operand kind: {kind}")
        output.append(f'            case "{kind}" -> switch (value) {{')
        for enumerant in definition.get("enumerants", []):
            raw_value = enumerant["value"]
            numeric_value = int(raw_value, 0) if isinstance(raw_value, str) else int(raw_value)
            parameters = java_string_array(enumerant.get("parameters", []))
            output.append(f"                case {numeric_value} -> {parameters};")
        output.extend(("                default -> null;", "            };"))

    output.extend((
        "            default -> null;",
        "        };",
        "    }",
        "}",
        "",
    ))
    return "\n".join(output)


def main() -> None:
    if len(sys.argv) != 3:
        raise SystemExit(__doc__)
    source = Path(sys.argv[1])
    destination = Path(sys.argv[2])
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_text(generate(source), encoding="utf-8")


if __name__ == "__main__":
    main()
