#!/usr/bin/env python3
"""Generate Shandy's SPIR-V operand metadata from the Khronos core grammar.

Usage:
    python tools/generate_spirv_operand_grammar.py \
        path/to/spirv.core.grammar.json \
        common/src/main/java/dev/chunkover/shandy/runtime/SpirvOperandGrammarData.java

The generated metadata is pinned to SPIR-V 1.6 revision 9. Update the
version check deliberately when adopting a newer Khronos grammar.
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

PACKAGE = "dev.chunkover.shandy.runtime"

SUPPORTED_OPCODES = frozenset({
    12, 15, 16, 54, 55, 57, 59, 61, 62, 63, 64, 65, 66, 67, 68, 70,
    71, 72, 74, 75, 87, 88, 89, 90, 91, 92, 93, 94,
    245, 246, 247, 249, 250, 254, 331, 4456,
})


def java_string(value: str) -> str:
    return json.dumps(value)


def java_value(value: int | str) -> int:
    try:
        return int(value, 0) if isinstance(value, str) else int(value)
    except (TypeError, ValueError):
        raise SystemExit(f"Invalid SPIR-V integer value {value!r}") from None


def parameter_token(parameter: dict[str, str]) -> str:
    return parameter["kind"] + parameter.get("quantifier", "")


def parameter_array(parameters: list[dict[str, str]]) -> str:
    if not parameters:
        return "EMPTY"
    values = ", ".join(java_string(parameter_token(item)) for item in parameters)
    return f"new String[] {{ {values} }}"


def validate_quantifier(owner: str, operand: dict) -> None:
    quantifier = operand.get("quantifier", "")
    if not isinstance(quantifier, str) or quantifier not in ("", "?", "*"):
        raise SystemExit(
            f"{owner} has invalid SPIR-V operand quantifier {quantifier!r}"
        )


def validate_composite_graph(operand_kinds: list[dict]) -> None:
    composites = {
        item["kind"]: item.get("bases", [])
        for item in operand_kinds if item["category"] == "Composite"
    }
    state: dict[str, int] = {}
    path: list[str] = []

    def visit(name: str) -> None:
        state[name] = 1
        path.append(name)
        for base in composites[name]:
            if base not in composites:
                continue
            if state.get(base) == 1:
                cycle_start = path.index(base)
                cycle = " -> ".join(path[cycle_start:] + [base])
                raise SystemExit(f"Cyclic SPIR-V composite operand: {cycle}")
            if state.get(base, 0) == 0:
                visit(base)
        path.pop()
        state[name] = 2

    for name in composites:
        if state.get(name, 0) == 0:
            visit(name)


def validate_enum_definitions(operand_kind: dict) -> None:
    kind = operand_kind["kind"]
    enumerants = operand_kind.get("enumerants", [])
    if not isinstance(enumerants, list):
        raise SystemExit(f"Operand kind {kind} has invalid enumerants list")
    for entry in enumerants:
        if not isinstance(entry, dict) or not isinstance(entry.get("enumerant"), str):
            raise SystemExit(f"Operand kind {kind} has an invalid enumerant definition")
        value = entry.get("value")
        if isinstance(value, bool) or not isinstance(value, (int, str)):
            raise SystemExit(f"Enumerant {kind}.{entry['enumerant']} has an invalid value")
        aliases = entry.get("aliases", [])
        if not isinstance(aliases, list) or any(not isinstance(alias, str) or not alias for alias in aliases):
            raise SystemExit(f"Enumerant {kind}.{entry['enumerant']} has invalid aliases")
    names = [entry["enumerant"] for entry in enumerants]
    if len(names) != len(set(names)):
        if kind == "Capability":
            raise SystemExit("Duplicate SPIR-V capability enumerant name")
        raise SystemExit(f"Duplicate SPIR-V enumerant name in {kind}")

    values: dict[int, str] = {}
    for entry in enumerants:
        name = entry["enumerant"]
        value = java_value(entry["value"])
        if value < 0 or value > 0x7FFFFFFF:
            raise SystemExit(
                f"SPIR-V enumerant {kind}.{name} is outside the supported 32-bit range"
            )
        if value in values:
            raise SystemExit(
                f"Duplicate SPIR-V enumerant value in {kind}: "
                f"{values[value]} and {name} both use {value}"
            )
        values[value] = name

        if operand_kind["category"] == "BitEnum" and value != 0:
            if value & (value - 1):
                raise SystemExit(
                    f"BitEnum {kind}.{name} has a value that is not a single bit: {value}"
                )

    aliases: set[str] = set()
    name_set = set(names)
    for entry in enumerants:
        for alias in entry.get("aliases", []):
            if alias in name_set or alias in aliases:
                raise SystemExit(
                    f"Duplicate or conflicting SPIR-V enumerant alias in {kind}: {alias}"
                )
            aliases.add(alias)



def validate_enumerant_capabilities(operand_kinds: list[dict], capability_kind: dict) -> None:
    known_capabilities = {
        entry["enumerant"] for entry in capability_kind["enumerants"]
    }
    for operand_kind in operand_kinds:
        if operand_kind["kind"] == "Capability":
            continue
        if operand_kind["category"] not in ("BitEnum", "ValueEnum"):
            continue
        for entry in operand_kind.get("enumerants", []):
            name = entry["enumerant"]
            requirements = entry.get("capabilities", [])
            if not isinstance(requirements, list) or any(
                not isinstance(requirement, str) or not requirement
                for requirement in requirements
            ):
                raise SystemExit(
                    f"Enumerant {operand_kind['kind']}.{name} has invalid capability requirements"
                )
            if len(requirements) != len(set(requirements)):
                raise SystemExit(
                    f"Enumerant {operand_kind['kind']}.{name} has duplicate capability requirements"
                )
            for requirement in requirements:
                if requirement not in known_capabilities:
                    raise SystemExit(
                        f"Enumerant {operand_kind['kind']}.{name} "
                        f"references unknown capability {requirement}"
                    )


def capability_dependency_cases(capability_kind: dict) -> list[str]:
    enumerants = capability_kind.get("enumerants", [])
    names = [entry["enumerant"] for entry in enumerants]
    if len(names) != len(set(names)):
        raise SystemExit("Duplicate SPIR-V capability enumerant name")

    capability_values = {
        entry["enumerant"]: java_value(entry["value"])
        for entry in enumerants
    }
    dependencies_by_name = {}
    for entry in enumerants:
        name = entry["enumerant"]
        dependencies = entry.get("capabilities", [])
        if not isinstance(dependencies, list) or any(
            not isinstance(dependency, str) or not dependency
            for dependency in dependencies
        ):
            raise SystemExit(f"Capability {name} has invalid dependencies")
        dependencies_by_name[name] = dependencies

    for name, dependencies in dependencies_by_name.items():
        if len(dependencies) != len(set(dependencies)):
            raise SystemExit(f"Capability {name} has duplicate dependencies")
        for dependency in dependencies:
            if dependency not in capability_values:
                raise SystemExit(
                    f"Capability {name} references unknown dependency {dependency}"
                )

    state: dict[str, int] = {}
    path: list[str] = []

    def visit(name: str) -> None:
        state[name] = 1
        path.append(name)
        for dependency in dependencies_by_name[name]:
            if state.get(dependency) == 1:
                cycle_start = path.index(dependency)
                cycle = " -> ".join(path[cycle_start:] + [dependency])
                raise SystemExit(f"Cyclic SPIR-V capability dependency: {cycle}")
            if state.get(dependency, 0) == 0:
                visit(dependency)
        path.pop()
        state[name] = 2

    for name in dependencies_by_name:
        if state.get(name, 0) == 0:
            visit(name)

    cases = []
    for entry in enumerants:
        dependencies = [
            capability_values[name] for name in entry.get("capabilities", [])
        ]
        if dependencies:
            values = ", ".join(map(str, dependencies))
            cases.append(
                f"            case {java_value(entry['value'])} -> new int[] {{ {values} }};"
            )
    return cases


def generate(grammar_path: Path, supported_opcodes: set[int] | frozenset[int] = SUPPORTED_OPCODES) -> str:
    try:
        grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        raise SystemExit(f"Unable to read SPIR-V grammar: {error}") from None
    if not isinstance(grammar, dict):
        raise SystemExit("SPIR-V grammar root must be an object")
    if not isinstance(grammar.get("operand_kinds"), list):
        raise SystemExit("SPIR-V grammar operand_kinds must be an array")
    if not isinstance(grammar.get("instructions"), list):
        raise SystemExit("SPIR-V grammar instructions must be an array")
    version = (grammar.get("major_version"), grammar.get("minor_version"), grammar.get("revision"))
    if any(isinstance(part, bool) or not isinstance(part, int) for part in version):
        raise SystemExit(f"SPIR-V grammar has invalid version fields: {version}")
    if version != (1, 6, 9):
        raise SystemExit(f"Expected SPIR-V 1.6 revision 9, got {version}")

    operand_kinds = grammar["operand_kinds"]
    for item in operand_kinds:
        if not isinstance(item, dict) or not isinstance(item.get("kind"), str) or not item["kind"]:
            raise SystemExit("SPIR-V grammar contains an invalid operand kind definition")
    kind_names = [item["kind"] for item in operand_kinds]
    if len(kind_names) != len(set(kind_names)):
        raise SystemExit("Duplicate SPIR-V operand kind")

    known_kinds = set(kind_names)
    supported_categories = {"BitEnum", "ValueEnum", "Id", "Literal", "Composite"}
    for item in operand_kinds:
        category = item.get("category")
        if not isinstance(category, str) or category not in supported_categories:
            raise SystemExit(
                f"Operand kind {item['kind']} has unsupported category {category}"
            )
        if "enumerants" in item and not isinstance(item["enumerants"], list):
            raise SystemExit(f"Operand kind {item['kind']} has invalid enumerants list")
        if category in ("ValueEnum", "BitEnum"):
            validate_enum_definitions(item)
        if category == "Composite" and not item.get("bases"):
            raise SystemExit(f"Composite operand kind {item['kind']} has no bases")
        if "bases" in item and (
            not isinstance(item["bases"], list)
            or any(not isinstance(base, str) for base in item["bases"])
        ):
            raise SystemExit(f"Composite operand kind {item['kind']} has invalid bases")
        for base in item.get("bases", []):
            if base not in known_kinds:
                raise SystemExit(
                    f"Operand kind {item['kind']} references unknown base {base}"
                )
        for enumerant in item.get("enumerants", []):
            parameters = enumerant.get("parameters", [])
            if not isinstance(parameters, list):
                raise SystemExit(
                    f"Enumerant {item['kind']}.{enumerant['enumerant']} has invalid parameters"
                )
            for parameter in parameters:
                if not isinstance(parameter, dict) or not isinstance(parameter.get("kind"), str):
                    raise SystemExit(
                        f"Enumerant {item['kind']}.{enumerant['enumerant']} has an invalid parameter"
                    )
                validate_quantifier(
                    f"Enumerant {item['kind']}.{enumerant['enumerant']}", parameter
                )
                parameter_kind = parameter["kind"]
                if parameter_kind not in known_kinds:
                    raise SystemExit(
                        f"Enumerant {item['kind']}.{enumerant['enumerant']} "
                        f"references unknown operand kind {parameter_kind}"
                    )

    validate_composite_graph(operand_kinds)
    capability_kind = next(
        (item for item in operand_kinds if item["kind"] == "Capability"), None
    )
    if capability_kind is None:
        raise SystemExit("SPIR-V grammar is missing the Capability operand kind")
    if capability_kind["category"] != "ValueEnum":
        raise SystemExit("Capability operand kind must use the ValueEnum category")
    if not isinstance(capability_kind.get("enumerants"), list):
        raise SystemExit("Capability operand kind must define an enumerants array")
    capability_cases = capability_dependency_cases(capability_kind)
    capability_values = {
        entry["enumerant"]: java_value(entry["value"])
        for entry in capability_kind["enumerants"]
    }
    validate_enumerant_capabilities(operand_kinds, capability_kind)
    enumerant_capability_cases: list[str] = []
    for item in operand_kinds:
        if item["category"] not in ("BitEnum", "ValueEnum") or item["kind"] == "Capability":
            continue
        entries = [
            entry for entry in item.get("enumerants", [])
            if entry.get("capabilities")
        ]
        if not entries:
            continue
        enumerant_capability_cases.append(
            f'            case {java_string(item["kind"])} -> switch (value) {{'
        )
        for entry in entries:
            required = ", ".join(
                str(capability_values[name]) for name in entry["capabilities"]
            )
            enumerant_capability_cases.append(
                f'                case {java_value(entry["value"])} -> new int[] {{ {required} }};'
            )
        enumerant_capability_cases.extend(
            ("                default -> EMPTY_CAPABILITIES;", "            };")
        )
    category_cases = [
        f'            case {java_string(item["kind"])} -> {java_string(item["category"])};'
        for item in operand_kinds
    ]
    composite_cases = [
        f'            case {java_string(item["kind"])} -> new String[] {{ '
        + ", ".join(java_string(base) for base in item["bases"])
        + " };"
        for item in operand_kinds if item["category"] == "Composite"
    ]

    value_enum_cases: list[str] = []
    bit_enum_cases: list[str] = []
    for item in operand_kinds:
        category = item["category"]
        if category == "ValueEnum":
            value_enum_cases.append(
                f'            case {java_string(item["kind"])} -> switch (value) {{'
            )
            for enumerant in item.get("enumerants", []):
                value = java_value(enumerant["value"])
                parameters = parameter_array(enumerant.get("parameters", []))
                value_enum_cases.append(f"                case {value} -> {parameters};")
            value_enum_cases.extend(("                default -> null;", "            };"))
        elif category == "BitEnum":
            enumerants = [
                entry for entry in item.get("enumerants", [])
                if java_value(entry["value"]) != 0
            ]
            masks = [java_value(entry["value"]) for entry in enumerants]
            parameters = [parameter_array(entry.get("parameters", [])) for entry in enumerants]
            bit_enum_cases.append(
                f'            case {java_string(item["kind"])} -> bitParameters(value,'
            )
            bit_enum_cases.append(
                "                    new int[] { " + ", ".join(map(str, masks)) + " },"
            )
            bit_enum_cases.append(
                "                    new String[][] { " + ", ".join(parameters) + " });"
            )

    id_operand_cases: list[str] = []
    for instruction in grammar["instructions"]:
        opcode = instruction["opcode"]
        operands = instruction.get("operands", [])
        positions = {"IdScope": [], "IdMemorySemantics": []}
        for index, operand in enumerate(operands):
            kind = operand["kind"]
            if kind not in positions:
                continue
            if operand.get("quantifier", ""):
                raise SystemExit(
                    f"Instruction {instruction['opname']} has repeated {kind} operand"
                )
            for preceding in operands[:index]:
                preceding_kind = preceding["kind"]
                if preceding.get("quantifier", ""):
                    raise SystemExit(
                        f"Instruction {instruction['opname']} has a variable-width "
                        f"operand before {kind}"
                    )
                if preceding_kind not in known_kinds and preceding_kind not in (
                    "IdResultType", "IdResult"
                ):
                    raise SystemExit(
                        f"Instruction {instruction['opname']} references unknown operand kind "
                        f"{preceding_kind}"
                    )
                if preceding_kind in known_kinds and next(
                    item for item in operand_kinds if item["kind"] == preceding_kind
                )["category"] == "Composite":
                    raise SystemExit(
                        f"Instruction {instruction['opname']} has an unsupported "
                        f"operand before {kind}"
                    )
            positions[kind].append(index + 1)
        if any(positions.values()):
            cases = []
            for kind, indices in positions.items():
                if indices:
                    cases.append(
                        f'                case {java_string(kind)} -> new int[] {{ '
                        + ", ".join(map(str, indices)) + " };"
                    )
            id_operand_cases.append(
                f"            case {opcode} -> switch (kind) {{\n"
                + "\n".join(cases)
                + "\n                default -> EMPTY_INDICES;\n            };"
            )

    memory_access_operand_cases: list[str] = []
    for instruction in grammar["instructions"]:
        indices = []
        for index, operand in enumerate(instruction.get("operands", [])):
            if operand["kind"] != "MemoryAccess":
                continue
            # A fixed word index is safe only when every preceding operand has
            # a fixed one-word encoding. Optional/repeated prefixes are handled
            # by the runtime's instruction-specific parser.
            if any(item.get("quantifier", "") for item in instruction["operands"][:index]):
                continue
            for preceding in instruction["operands"][:index]:
                preceding_kind = preceding["kind"]
                if preceding_kind in known_kinds and next(
                    item for item in operand_kinds if item["kind"] == preceding_kind
                )["category"] == "Composite":
                    raise SystemExit(
                        f"Instruction {instruction['opname']} has an unsupported "
                        f"operand before MemoryAccess"
                    )
            indices.append(index + 1)
        if indices:
            memory_access_operand_cases.append(
                f'            case {instruction["opcode"]} -> new int[] {{ '
                + ", ".join(map(str, indices)) + " };"
            )

    # Keep this focused on instruction families whose operand semantics are
    # currently implemented by Shandy. New opcodes are added deliberately.
    instruction_cases: list[str] = []
    found_opcodes: set[int] = set()
    all_opcodes: set[int] = set()
    for instruction in grammar["instructions"]:
        if (
            not isinstance(instruction, dict)
            or not isinstance(instruction.get("opname"), str)
            or not instruction["opname"]
        ):
            raise SystemExit("SPIR-V grammar contains an invalid instruction definition")
        opcode = instruction.get("opcode")
        if isinstance(opcode, bool) or not isinstance(opcode, int) or not 0 <= opcode <= 0xFFFF:
            raise SystemExit(
                f"Instruction {instruction['opname']} has invalid SPIR-V opcode {opcode}"
            )
        if opcode in all_opcodes:
            raise SystemExit(f"Duplicate SPIR-V instruction opcode {opcode}")
        all_opcodes.add(opcode)
        instruction_operands = instruction.get("operands", [])
        if not isinstance(instruction_operands, list):
            raise SystemExit(f"Instruction {instruction['opname']} has invalid operands")
        for operand in instruction_operands:
            if not isinstance(operand, dict) or not isinstance(operand.get("kind"), str):
                raise SystemExit(f"Instruction {instruction['opname']} has an invalid operand")
            validate_quantifier(f"Instruction {instruction['opname']}", operand)
            kind = operand["kind"]
            if kind not in known_kinds and kind not in ("IdResultType", "IdResult"):
                raise SystemExit(
                    f"Instruction {instruction['opname']} references unknown operand kind {kind}"
                )
        if opcode not in supported_opcodes:
            continue
        found_opcodes.add(opcode)
        first_operand_word = 1
        operands = []
        for operand in instruction_operands:
            validate_quantifier(f"Instruction {instruction['opname']}", operand)
            kind = operand["kind"]
            if kind not in known_kinds and kind not in ("IdResultType", "IdResult"):
                raise SystemExit(
                    f"Instruction {instruction['opname']} references unknown operand kind {kind}"
                )
            if kind in ("IdResultType", "IdResult"):
                first_operand_word += 1
            else:
                operands.append(parameter_token(operand))
        instruction_cases.append(
            f"            case {opcode} -> new InstructionLayout({first_operand_word}, "
            + parameter_array([{"kind": item} for item in operands]) + ");"
        )

    missing_opcodes = supported_opcodes - found_opcodes
    if missing_opcodes:
        missing = ", ".join(str(opcode) for opcode in sorted(missing_opcodes))
        raise SystemExit(f"SPIR-V grammar is missing selected opcodes: {missing}")

    output = [
        f"package {PACKAGE};",
        "",
        "import java.util.ArrayList;",
        "import java.util.List;",
        "",
        "/**",
        " * Generated operand metadata from Khronos SPIR-V 1.6 revision 9.",
        " *",
        " * <p>Source: KhronosGroup/SPIRV-Headers,",
        " * include/spirv/unified1/spirv.core.grammar.json at SPIRV-Headers",
        " * commit 7944ae8122329d77f6618b5984bd95335828eb1a. Regenerate with",
        " * tools/generate_spirv_operand_grammar.py.</p>",
        " */",
        "final class SpirvOperandGrammarData {",
        "    private static final String[] EMPTY = new String[0];",
        "    private static final int[] EMPTY_CAPABILITIES = new int[0];",
        "    private static final int[] EMPTY_INDICES = new int[0];",
        "",
        "    private SpirvOperandGrammarData() {}",
        "",
        "    record InstructionLayout(int firstOperandWord, String[] operands) {}",
        "",
        "    static InstructionLayout instruction(int opcode) {",
        "        return switch (opcode) {",
        *instruction_cases,
        "            default -> null;",
        "        };",
        "    }",
        "",
        "    /** Returns encoded word indices for ID operands of the requested grammar kind. */",
        "    static int[] instructionIdOperandIndices(int opcode, String kind) {",
        "        return switch (opcode) {",
        *id_operand_cases,
        "            default -> EMPTY_INDICES;",
        "        };",
        "    }",
        "",
        "    /** Returns fixed encoded word indices for MemoryAccess operands. */",
        "    static int[] instructionMemoryAccessOperandIndices(int opcode) {",
        "        return switch (opcode) {",
        *memory_access_operand_cases,
        "            default -> EMPTY_INDICES;",
        "        };",
        "    }",
        "",
        "    /** Returns the capabilities implicitly required by a declared capability. */",
        "    static int[] capabilityDependencies(int capability) {",
        "        return switch (capability) {",
        *capability_cases,
        "            default -> EMPTY_CAPABILITIES;",
        "        };",
        "    }",
        "",
        "    /** Returns the capabilities required to use a specific non-Capability enumerant. */",
        "    static int[] enumerantCapabilities(String kind, int value) {",
        "        return switch (kind) {",
        *enumerant_capability_cases,
        "            default -> EMPTY_CAPABILITIES;",
        "        };",
        "    }",
        "",
        "    static String category(String kind) {",
        "        return switch (kind) {",
        *category_cases,
        "            default -> null;",
        "        };",
        "    }",
        "",
        "    static String[] composite(String kind) {",
        "        return switch (kind) {",
        *composite_cases,
        "            default -> null;",
        "        };",
        "    }",
        "",
        "    /** Returns enumerant parameters, or null when the value is unknown. */",
        "    static String[] parameters(String kind, int value) {",
        "        return switch (kind) {",
        *value_enum_cases,
        *bit_enum_cases,
        "            default -> null;",
        "        };",
        "    }",
        "",
        "    private static String[] bitParameters(int value, int[] masks, String[][] parameters) {",
        "        if (value == 0) return EMPTY;",
        "        int remaining = value;",
        "        List<String> result = new ArrayList<>();",
        "        for (int index = 0; index < masks.length; index++) {",
        "            int mask = masks[index];",
        "            if ((remaining & mask) == mask) {",
        "                for (String parameter : parameters[index]) result.add(parameter);",
        "                remaining &= ~mask;",
        "            }",
        "        }",
        "        return remaining == 0 ? result.toArray(String[]::new) : null;",
        "    }",
        "}",
        "",
    ]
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
