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
    245, 246, 247, 249, 250, 254, 331,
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
    validate_enumerant_capabilities(operand_kinds, capability_kind)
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
        "            case \"ImageOperands\" -> switch (value) {",
        "                case 1 -> new int[] { 1 };",
        "                case 16 -> new int[] { 25 };",
        "                case 32 -> new int[] { 25 };",
        "                case 128 -> new int[] { 42 };",
        "                case 256 -> new int[] { 5345 };",
        "                case 512 -> new int[] { 5345 };",
        "                case 1024 -> new int[] { 5345 };",
        "                case 2048 -> new int[] { 5345 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"FPFastMathMode\" -> switch (value) {",
        "                case 65536 -> new int[] { 6029, 5837 };",
        "                case 131072 -> new int[] { 6029, 5837 };",
        "                case 262144 -> new int[] { 6029 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"LoopControl\" -> switch (value) {",
        "                case 65536 -> new int[] { 5888 };",
        "                case 131072 -> new int[] { 5888 };",
        "                case 262144 -> new int[] { 5888 };",
        "                case 524288 -> new int[] { 5888 };",
        "                case 1048576 -> new int[] { 5888 };",
        "                case 2097152 -> new int[] { 5888 };",
        "                case 4194304 -> new int[] { 5888 };",
        "                case 8388608 -> new int[] { 5888 };",
        "                case 16777216 -> new int[] { 5888 };",
        "                case 33554432 -> new int[] { 5888 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"FunctionControl\" -> switch (value) {",
        "                case 65536 -> new int[] { 6094 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"MemorySemantics\" -> switch (value) {",
        "                case 64 -> new int[] { 1 };",
        "                case 1024 -> new int[] { 21 };",
        "                case 4096 -> new int[] { 5345 };",
        "                case 8192 -> new int[] { 5345 };",
        "                case 16384 -> new int[] { 5345 };",
        "                case 32768 -> new int[] { 5345 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"MemoryAccess\" -> switch (value) {",
        "                case 8 -> new int[] { 5345 };",
        "                case 16 -> new int[] { 5345 };",
        "                case 32 -> new int[] { 5345 };",
        "                case 65536 -> new int[] { 5910 };",
        "                case 131072 -> new int[] { 5910 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"KernelProfilingInfo\" -> switch (value) {",
        "                case 1 -> new int[] { 6 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"RayFlags\" -> switch (value) {",
        "                case 0 -> new int[] { 4472, 4479 };",
        "                case 1 -> new int[] { 4472, 4479 };",
        "                case 2 -> new int[] { 4472, 4479 };",
        "                case 4 -> new int[] { 4472, 4479 };",
        "                case 8 -> new int[] { 4472, 4479 };",
        "                case 16 -> new int[] { 4472, 4479 };",
        "                case 32 -> new int[] { 4472, 4479 };",
        "                case 64 -> new int[] { 4472, 4479 };",
        "                case 128 -> new int[] { 4472, 4479 };",
        "                case 256 -> new int[] { 4478 };",
        "                case 512 -> new int[] { 4478 };",
        "                case 1024 -> new int[] { 5381 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"FragmentShadingRate\" -> switch (value) {",
        "                case 1 -> new int[] { 4422 };",
        "                case 2 -> new int[] { 4422 };",
        "                case 4 -> new int[] { 4422 };",
        "                case 8 -> new int[] { 4422 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"RawAccessChainOperands\" -> switch (value) {",
        "                case 1 -> new int[] { 5414 };",
        "                case 2 -> new int[] { 5414 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"ExecutionModel\" -> switch (value) {",
        "                case 0 -> new int[] { 1 };",
        "                case 1 -> new int[] { 3 };",
        "                case 2 -> new int[] { 3 };",
        "                case 3 -> new int[] { 2 };",
        "                case 4 -> new int[] { 1 };",
        "                case 5 -> new int[] { 1 };",
        "                case 6 -> new int[] { 6 };",
        "                case 5267 -> new int[] { 5266 };",
        "                case 5268 -> new int[] { 5266 };",
        "                case 5313 -> new int[] { 5340, 4479 };",
        "                case 5314 -> new int[] { 5340, 4479 };",
        "                case 5315 -> new int[] { 5340, 4479 };",
        "                case 5316 -> new int[] { 5340, 4479 };",
        "                case 5317 -> new int[] { 5340, 4479 };",
        "                case 5318 -> new int[] { 5340, 4479 };",
        "                case 5364 -> new int[] { 5283 };",
        "                case 5365 -> new int[] { 5283 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"AddressingModel\" -> switch (value) {",
        "                case 1 -> new int[] { 4 };",
        "                case 2 -> new int[] { 4 };",
        "                case 5348 -> new int[] { 5347 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"MemoryModel\" -> switch (value) {",
        "                case 0 -> new int[] { 1 };",
        "                case 1 -> new int[] { 1 };",
        "                case 2 -> new int[] { 6 };",
        "                case 3 -> new int[] { 5345 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"ExecutionMode\" -> switch (value) {",
        "                case 0 -> new int[] { 2 };",
        "                case 1 -> new int[] { 3 };",
        "                case 2 -> new int[] { 3 };",
        "                case 3 -> new int[] { 3 };",
        "                case 4 -> new int[] { 3 };",
        "                case 5 -> new int[] { 3 };",
        "                case 6 -> new int[] { 1 };",
        "                case 7 -> new int[] { 1 };",
        "                case 8 -> new int[] { 1 };",
        "                case 9 -> new int[] { 1 };",
        "                case 10 -> new int[] { 3 };",
        "                case 11 -> new int[] { 53 };",
        "                case 12 -> new int[] { 1 };",
        "                case 14 -> new int[] { 1 };",
        "                case 15 -> new int[] { 1 };",
        "                case 16 -> new int[] { 1 };",
        "                case 18 -> new int[] { 6 };",
        "                case 19 -> new int[] { 2 };",
        "                case 20 -> new int[] { 2 };",
        "                case 21 -> new int[] { 2 };",
        "                case 22 -> new int[] { 2, 3 };",
        "                case 23 -> new int[] { 2 };",
        "                case 24 -> new int[] { 3 };",
        "                case 25 -> new int[] { 3 };",
        "                case 26 -> new int[] { 2, 3, 5266, 5283 };",
        "                case 27 -> new int[] { 2, 5266, 5283 };",
        "                case 28 -> new int[] { 2 };",
        "                case 29 -> new int[] { 2 };",
        "                case 30 -> new int[] { 6 };",
        "                case 31 -> new int[] { 6 };",
        "                case 33 -> new int[] { 6 };",
        "                case 34 -> new int[] { 6 };",
        "                case 35 -> new int[] { 58 };",
        "                case 36 -> new int[] { 58 };",
        "                case 37 -> new int[] { 58 };",
        "                case 39 -> new int[] { 6 };",
        "                case 4169 -> new int[] { 4166 };",
        "                case 4170 -> new int[] { 4167 };",
        "                case 4171 -> new int[] { 4168 };",
        "                case 4421 -> new int[] { 1 };",
        "                case 4446 -> new int[] { 4447 };",
        "                case 4459 -> new int[] { 4464 };",
        "                case 4460 -> new int[] { 4465 };",
        "                case 4461 -> new int[] { 4466 };",
        "                case 4462 -> new int[] { 4467 };",
        "                case 4463 -> new int[] { 4468 };",
        "                case 4489 -> new int[] { 4495 };",
        "                case 4490 -> new int[] { 4495 };",
        "                case 4507 -> new int[] { 4506 };",
        "                case 4508 -> new int[] { 4506 };",
        "                case 5017 -> new int[] { 1 };",
        "                case 5027 -> new int[] { 5013 };",
        "                case 5069 -> new int[] { 5067 };",
        "                case 5070 -> new int[] { 5067 };",
        "                case 5071 -> new int[] { 5067 };",
        "                case 5072 -> new int[] { 5067 };",
        "                case 5073 -> new int[] { 5067 };",
        "                case 5077 -> new int[] { 5067 };",
        "                case 5079 -> new int[] { 5013 };",
        "                case 5080 -> new int[] { 5013 };",
        "                case 5081 -> new int[] { 5013 };",
        "                case 5082 -> new int[] { 5013 };",
        "                case 5083 -> new int[] { 5013 };",
        "                case 5084 -> new int[] { 5013 };",
        "                case 5088 -> new int[] { 5087 };",
        "                case 5089 -> new int[] { 5087 };",
        "                case 5102 -> new int[] { 5067 };",
        "                case 5157 -> new int[] { 5156 };",
        "                case 5269 -> new int[] { 5266, 5283 };",
        "                case 5270 -> new int[] { 5266, 5283 };",
        "                case 5289 -> new int[] { 5288 };",
        "                case 5290 -> new int[] { 5350 };",
        "                case 5298 -> new int[] { 5266, 5283 };",
        "                case 5366 -> new int[] { 5378 };",
        "                case 5367 -> new int[] { 5378 };",
        "                case 5368 -> new int[] { 5363 };",
        "                case 5369 -> new int[] { 5363 };",
        "                case 5370 -> new int[] { 5372 };",
        "                case 5371 -> new int[] { 5372 };",
        "                case 5427 -> new int[] { 5426 };",
        "                case 5452 -> new int[] { 5453 };",
        "                case 5618 -> new int[] { 5617 };",
        "                case 5620 -> new int[] { 5582 };",
        "                case 5621 -> new int[] { 5582 };",
        "                case 5622 -> new int[] { 5582 };",
        "                case 5623 -> new int[] { 5582 };",
        "                case 5893 -> new int[] { 5892 };",
        "                case 5894 -> new int[] { 5892 };",
        "                case 5895 -> new int[] { 5892 };",
        "                case 5896 -> new int[] { 5897 };",
        "                case 5903 -> new int[] { 5897 };",
        "                case 6023 -> new int[] { 1 };",
        "                case 6028 -> new int[] { 6029 };",
        "                case 6031 -> new int[] { 6032 };",
        "                case 6154 -> new int[] { 5897 };",
        "                case 6160 -> new int[] { 6161 };",
        "                case 6417 -> new int[] { 5617 };",
        "                case 6461 -> new int[] { 6460 };",
        "                case 6462 -> new int[] { 6460 };",
        "                case 6463 -> new int[] { 6460 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"StorageClass\" -> switch (value) {",
        "                case 2 -> new int[] { 1 };",
        "                case 3 -> new int[] { 1 };",
        "                case 6 -> new int[] { 1, 5617 };",
        "                case 8 -> new int[] { 38 };",
        "                case 9 -> new int[] { 1 };",
        "                case 10 -> new int[] { 21 };",
        "                case 12 -> new int[] { 1 };",
        "                case 4172 -> new int[] { 4166 };",
        "                case 4491 -> new int[] { 4495 };",
        "                case 5068 -> new int[] { 5067 };",
        "                case 5328 -> new int[] { 5340, 4479 };",
        "                case 5329 -> new int[] { 5340, 4479 };",
        "                case 5338 -> new int[] { 5340, 4479 };",
        "                case 5339 -> new int[] { 5340, 4479 };",
        "                case 5342 -> new int[] { 5340, 4479 };",
        "                case 5343 -> new int[] { 5340, 4479 };",
        "                case 5349 -> new int[] { 5347 };",
        "                case 5385 -> new int[] { 5383 };",
        "                case 5402 -> new int[] { 5283 };",
        "                case 5411 -> new int[] { 5388 };",
        "                case 5605 -> new int[] { 5603 };",
        "                case 5936 -> new int[] { 5935 };",
        "                case 5937 -> new int[] { 5935 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"Dim\" -> switch (value) {",
        "                case 0 -> new int[] { 43 };",
        "                case 3 -> new int[] { 1 };",
        "                case 4 -> new int[] { 37 };",
        "                case 5 -> new int[] { 46 };",
        "                case 6 -> new int[] { 40 };",
        "                case 4173 -> new int[] { 4166 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"ImageFormat\" -> switch (value) {",
        "                case 1 -> new int[] { 1 };",
        "                case 2 -> new int[] { 1 };",
        "                case 3 -> new int[] { 1 };",
        "                case 4 -> new int[] { 1 };",
        "                case 5 -> new int[] { 1 };",
        "                case 6 -> new int[] { 49 };",
        "                case 7 -> new int[] { 49 };",
        "                case 8 -> new int[] { 49 };",
        "                case 9 -> new int[] { 49 };",
        "                case 10 -> new int[] { 49 };",
        "                case 11 -> new int[] { 49 };",
        "                case 12 -> new int[] { 49 };",
        "                case 13 -> new int[] { 49 };",
        "                case 14 -> new int[] { 49 };",
        "                case 15 -> new int[] { 49 };",
        "                case 16 -> new int[] { 49 };",
        "                case 17 -> new int[] { 49 };",
        "                case 18 -> new int[] { 49 };",
        "                case 19 -> new int[] { 49 };",
        "                case 20 -> new int[] { 49 };",
        "                case 21 -> new int[] { 1 };",
        "                case 22 -> new int[] { 1 };",
        "                case 23 -> new int[] { 1 };",
        "                case 24 -> new int[] { 1 };",
        "                case 25 -> new int[] { 49 };",
        "                case 26 -> new int[] { 49 };",
        "                case 27 -> new int[] { 49 };",
        "                case 28 -> new int[] { 49 };",
        "                case 29 -> new int[] { 49 };",
        "                case 30 -> new int[] { 1 };",
        "                case 31 -> new int[] { 1 };",
        "                case 32 -> new int[] { 1 };",
        "                case 33 -> new int[] { 1 };",
        "                case 34 -> new int[] { 49 };",
        "                case 35 -> new int[] { 49 };",
        "                case 36 -> new int[] { 49 };",
        "                case 37 -> new int[] { 49 };",
        "                case 38 -> new int[] { 49 };",
        "                case 39 -> new int[] { 49 };",
        "                case 40 -> new int[] { 5016 };",
        "                case 41 -> new int[] { 5016 };",
        "                case 4510 -> new int[] { 4509 };",
        "                case 4511 -> new int[] { 4509 };",
        "                case 4512 -> new int[] { 4509 };",
        "                case 4513 -> new int[] { 4509 };",
        "                case 4514 -> new int[] { 4509 };",
        "                case 4515 -> new int[] { 4509 };",
        "                case 4516 -> new int[] { 4509 };",
        "                case 4517 -> new int[] { 4509 };",
        "                case 4518 -> new int[] { 4509 };",
        "                case 4519 -> new int[] { 4509 };",
        "                case 4520 -> new int[] { 4509 };",
        "                case 4521 -> new int[] { 4509 };",
        "                case 4522 -> new int[] { 4509 };",
        "                case 4523 -> new int[] { 4509 };",
        "                case 4524 -> new int[] { 4509 };",
        "                case 4525 -> new int[] { 4509 };",
        "                case 4526 -> new int[] { 4509 };",
        "                case 4527 -> new int[] { 4509 };",
        "                case 4528 -> new int[] { 4509 };",
        "                case 4529 -> new int[] { 4509 };",
        "                case 4530 -> new int[] { 4509 };",
        "                case 4531 -> new int[] { 4509 };",
        "                case 4532 -> new int[] { 4509 };",
        "                case 4533 -> new int[] { 4509 };",
        "                case 4534 -> new int[] { 4509 };",
        "                case 4535 -> new int[] { 4509 };",
        "                case 4536 -> new int[] { 4509 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"FPDenormMode\" -> switch (value) {",
        "                case 0 -> new int[] { 5821 };",
        "                case 1 -> new int[] { 5821 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"QuantizationModes\" -> switch (value) {",
        "                case 0 -> new int[] { 5922 };",
        "                case 1 -> new int[] { 5922 };",
        "                case 2 -> new int[] { 5922 };",
        "                case 3 -> new int[] { 5922 };",
        "                case 4 -> new int[] { 5922 };",
        "                case 5 -> new int[] { 5922 };",
        "                case 6 -> new int[] { 5922 };",
        "                case 7 -> new int[] { 5922 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"FPOperationMode\" -> switch (value) {",
        "                case 0 -> new int[] { 5821 };",
        "                case 1 -> new int[] { 5821 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"OverflowModes\" -> switch (value) {",
        "                case 0 -> new int[] { 5922 };",
        "                case 1 -> new int[] { 5922 };",
        "                case 2 -> new int[] { 5922 };",
        "                case 3 -> new int[] { 5922 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"LinkageType\" -> switch (value) {",
        "                case 0 -> new int[] { 5 };",
        "                case 1 -> new int[] { 5 };",
        "                case 2 -> new int[] { 5 };",
        "                case 3 -> new int[] { 5181 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"AccessQualifier\" -> switch (value) {",
        "                case 0 -> new int[] { 6 };",
        "                case 1 -> new int[] { 6 };",
        "                case 2 -> new int[] { 6 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"HostAccessQualifier\" -> switch (value) {",
        "                case 0 -> new int[] { 6187 };",
        "                case 1 -> new int[] { 6187 };",
        "                case 2 -> new int[] { 6187 };",
        "                case 3 -> new int[] { 6187 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"FunctionParameterAttribute\" -> switch (value) {",
        "                case 0 -> new int[] { 6 };",
        "                case 1 -> new int[] { 6 };",
        "                case 2 -> new int[] { 6 };",
        "                case 3 -> new int[] { 6 };",
        "                case 4 -> new int[] { 6 };",
        "                case 5 -> new int[] { 6 };",
        "                case 6 -> new int[] { 6 };",
        "                case 7 -> new int[] { 6 };",
        "                case 5940 -> new int[] { 5939 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"Decoration\" -> switch (value) {",
        "                case 0 -> new int[] { 1 };",
        "                case 1 -> new int[] { 1, 6 };",
        "                case 2 -> new int[] { 1 };",
        "                case 3 -> new int[] { 1 };",
        "                case 4 -> new int[] { 0 };",
        "                case 5 -> new int[] { 0 };",
        "                case 6 -> new int[] { 1 };",
        "                case 7 -> new int[] { 0 };",
        "                case 8 -> new int[] { 1 };",
        "                case 9 -> new int[] { 1 };",
        "                case 10 -> new int[] { 6 };",
        "                case 13 -> new int[] { 1 };",
        "                case 14 -> new int[] { 1 };",
        "                case 15 -> new int[] { 3 };",
        "                case 16 -> new int[] { 1 };",
        "                case 17 -> new int[] { 35 };",
        "                case 18 -> new int[] { 1 };",
        "                case 22 -> new int[] { 6 };",
        "                case 26 -> new int[] { 1, 71 };",
        "                case 27 -> new int[] { 1, 71 };",
        "                case 28 -> new int[] { 6 };",
        "                case 29 -> new int[] { 54 };",
        "                case 30 -> new int[] { 1 };",
        "                case 31 -> new int[] { 1 };",
        "                case 32 -> new int[] { 1 };",
        "                case 33 -> new int[] { 1 };",
        "                case 34 -> new int[] { 1 };",
        "                case 35 -> new int[] { 1 };",
        "                case 36 -> new int[] { 53 };",
        "                case 37 -> new int[] { 53 };",
        "                case 38 -> new int[] { 6 };",
        "                case 40 -> new int[] { 6, 6029 };",
        "                case 41 -> new int[] { 5 };",
        "                case 42 -> new int[] { 1 };",
        "                case 43 -> new int[] { 40 };",
        "                case 44 -> new int[] { 6 };",
        "                case 45 -> new int[] { 4 };",
        "                case 46 -> new int[] { 6 };",
        "                case 47 -> new int[] { 4 };",
        "                case 4216 -> new int[] { 4212 };",
        "                case 5019 -> new int[] { 5067 };",
        "                case 5020 -> new int[] { 5067 };",
        "                case 5078 -> new int[] { 5067 };",
        "                case 5091 -> new int[] { 5067 };",
        "                case 5098 -> new int[] { 5067 };",
        "                case 5099 -> new int[] { 5067 };",
        "                case 5100 -> new int[] { 5067 };",
        "                case 5105 -> new int[] { 5067 };",
        "                case 5124 -> new int[] { 5128 };",
        "                case 5125 -> new int[] { 5128 };",
        "                case 5145 -> new int[] { 5146 };",
        "                case 5248 -> new int[] { 5249 };",
        "                case 5250 -> new int[] { 5251 };",
        "                case 5252 -> new int[] { 5255 };",
        "                case 5256 -> new int[] { 5259 };",
        "                case 5271 -> new int[] { 5266, 5283 };",
        "                case 5272 -> new int[] { 5266 };",
        "                case 5273 -> new int[] { 5266 };",
        "                case 5285 -> new int[] { 5284 };",
        "                case 5300 -> new int[] { 5301 };",
        "                case 5355 -> new int[] { 5347 };",
        "                case 5356 -> new int[] { 5347 };",
        "                case 5358 -> new int[] { 5423 };",
        "                case 5386 -> new int[] { 5383 };",
        "                case 5389 -> new int[] { 5388 };",
        "                case 5397 -> new int[] { 5423 };",
        "                case 5398 -> new int[] { 5390 };",
        "                case 5399 -> new int[] { 5390 };",
        "                case 5400 -> new int[] { 5390 };",
        "                case 5401 -> new int[] { 5390 };",
        "                case 5440 -> new int[] { 5429 };",
        "                case 5599 -> new int[] { 5617 };",
        "                case 5602 -> new int[] { 5604 };",
        "                case 5607 -> new int[] { 5606 };",
        "                case 5608 -> new int[] { 5606 };",
        "                case 5624 -> new int[] { 5617 };",
        "                case 5625 -> new int[] { 5617 };",
        "                case 5626 -> new int[] { 5617 };",
        "                case 5627 -> new int[] { 5617 };",
        "                case 5628 -> new int[] { 5617 };",
        "                case 5822 -> new int[] { 5821 };",
        "                case 5823 -> new int[] { 5821 };",
        "                case 5825 -> new int[] { 5824 };",
        "                case 5826 -> new int[] { 5824 };",
        "                case 5827 -> new int[] { 5824 };",
        "                case 5828 -> new int[] { 5824 };",
        "                case 5829 -> new int[] { 5824 };",
        "                case 5830 -> new int[] { 5824 };",
        "                case 5831 -> new int[] { 5824 };",
        "                case 5832 -> new int[] { 5824 };",
        "                case 5833 -> new int[] { 5824 };",
        "                case 5834 -> new int[] { 5824 };",
        "                case 5835 -> new int[] { 5824 };",
        "                case 5836 -> new int[] { 5824 };",
        "                case 5883 -> new int[] { 5824 };",
        "                case 5884 -> new int[] { 5824 };",
        "                case 5885 -> new int[] { 5824 };",
        "                case 5899 -> new int[] { 5898 };",
        "                case 5900 -> new int[] { 5898 };",
        "                case 5901 -> new int[] { 5898 };",
        "                case 5902 -> new int[] { 5898 };",
        "                case 5905 -> new int[] { 5904 };",
        "                case 5907 -> new int[] { 5906 };",
        "                case 5909 -> new int[] { 5908 };",
        "                case 5914 -> new int[] { 5910 };",
        "                case 5915 -> new int[] { 5910 };",
        "                case 5917 -> new int[] { 5916 };",
        "                case 5918 -> new int[] { 5916 };",
        "                case 5919 -> new int[] { 5916 };",
        "                case 5921 -> new int[] { 5920 };",
        "                case 5944 -> new int[] { 5943 };",
        "                case 6080 -> new int[] { 5821 };",
        "                case 6085 -> new int[] { 5617 };",
        "                case 6087 -> new int[] { 5617 };",
        "                case 6140 -> new int[] { 5617 };",
        "                case 6151 -> new int[] { 6150 };",
        "                case 6170 -> new int[] { 6169 };",
        "                case 6172 -> new int[] { 6171 };",
        "                case 6173 -> new int[] { 6171 };",
        "                case 6175 -> new int[] { 6174 };",
        "                case 6176 -> new int[] { 6174 };",
        "                case 6177 -> new int[] { 6174 };",
        "                case 6178 -> new int[] { 6174 };",
        "                case 6179 -> new int[] { 6174 };",
        "                case 6180 -> new int[] { 6174 };",
        "                case 6181 -> new int[] { 6174 };",
        "                case 6182 -> new int[] { 6174 };",
        "                case 6183 -> new int[] { 6174 };",
        "                case 6188 -> new int[] { 6187 };",
        "                case 6190 -> new int[] { 6189 };",
        "                case 6191 -> new int[] { 6189 };",
        "                case 6247 -> new int[] { 6245 };",
        "                case 6442 -> new int[] { 6441 };",
        "                case 6443 -> new int[] { 6441 };",
        "                case 7040 -> new int[] { 7041 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"BuiltIn\" -> switch (value) {",
        "                case 0 -> new int[] { 1 };",
        "                case 1 -> new int[] { 1 };",
        "                case 3 -> new int[] { 32 };",
        "                case 4 -> new int[] { 33 };",
        "                case 5 -> new int[] { 1 };",
        "                case 6 -> new int[] { 1 };",
        "                case 7 -> new int[] { 2, 3, 5340, 4479, 5266, 5283 };",
        "                case 8 -> new int[] { 2, 3 };",
        "                case 9 -> new int[] { 2, 69, 5254, 5266, 5283 };",
        "                case 10 -> new int[] { 57, 70, 5254, 5266, 5283 };",
        "                case 11 -> new int[] { 3 };",
        "                case 12 -> new int[] { 3 };",
        "                case 13 -> new int[] { 3 };",
        "                case 14 -> new int[] { 3 };",
        "                case 15 -> new int[] { 1 };",
        "                case 16 -> new int[] { 1 };",
        "                case 17 -> new int[] { 1 };",
        "                case 18 -> new int[] { 35 };",
        "                case 19 -> new int[] { 35 };",
        "                case 20 -> new int[] { 1 };",
        "                case 22 -> new int[] { 1 };",
        "                case 23 -> new int[] { 1 };",
        "                case 30 -> new int[] { 6 };",
        "                case 31 -> new int[] { 6 };",
        "                case 32 -> new int[] { 6 };",
        "                case 33 -> new int[] { 6 };",
        "                case 34 -> new int[] { 6 };",
        "                case 36 -> new int[] { 6, 61, 4423 };",
        "                case 37 -> new int[] { 6 };",
        "                case 38 -> new int[] { 6, 61 };",
        "                case 39 -> new int[] { 6 };",
        "                case 40 -> new int[] { 6, 61 };",
        "                case 41 -> new int[] { 6, 61, 4423 };",
        "                case 42 -> new int[] { 1 };",
        "                case 43 -> new int[] { 1 };",
        "                case 4160 -> new int[] { 4165 };",
        "                case 4161 -> new int[] { 4165 };",
        "                case 4162 -> new int[] { 4165 };",
        "                case 4163 -> new int[] { 4165 };",
        "                case 4164 -> new int[] { 4165 };",
        "                case 4416 -> new int[] { 4423, 64 };",
        "                case 4417 -> new int[] { 4423, 64 };",
        "                case 4418 -> new int[] { 4423, 64 };",
        "                case 4419 -> new int[] { 4423, 64 };",
        "                case 4420 -> new int[] { 4423, 64 };",
        "                case 4424 -> new int[] { 4427 };",
        "                case 4425 -> new int[] { 4427 };",
        "                case 4426 -> new int[] { 4427, 5266, 5283 };",
        "                case 4432 -> new int[] { 4422 };",
        "                case 4438 -> new int[] { 4437 };",
        "                case 4440 -> new int[] { 4439 };",
        "                case 4444 -> new int[] { 4422 };",
        "                case 4492 -> new int[] { 4495 };",
        "                case 4493 -> new int[] { 4495 };",
        "                case 4494 -> new int[] { 4495 };",
        "                case 5014 -> new int[] { 5013 };",
        "                case 5021 -> new int[] { 5067 };",
        "                case 5073 -> new int[] { 5067 };",
        "                case 5122 -> new int[] { 5128 };",
        "                case 5123 -> new int[] { 5128 };",
        "                case 5190 -> new int[] { 5191 };",
        "                case 5253 -> new int[] { 5255, 5266 };",
        "                case 5257 -> new int[] { 5259 };",
        "                case 5258 -> new int[] { 5259 };",
        "                case 5261 -> new int[] { 5260, 5266 };",
        "                case 5262 -> new int[] { 5260, 5266 };",
        "                case 5264 -> new int[] { 5265 };",
        "                case 5274 -> new int[] { 5266 };",
        "                case 5275 -> new int[] { 5266 };",
        "                case 5276 -> new int[] { 5266 };",
        "                case 5277 -> new int[] { 5266 };",
        "                case 5278 -> new int[] { 5266 };",
        "                case 5279 -> new int[] { 5266 };",
        "                case 5280 -> new int[] { 5266 };",
        "                case 5281 -> new int[] { 5266 };",
        "                case 5286 -> new int[] { 5284 };",
        "                case 5287 -> new int[] { 5284 };",
        "                case 5292 -> new int[] { 5291 };",
        "                case 5293 -> new int[] { 5291 };",
        "                case 5294 -> new int[] { 5283 };",
        "                case 5295 -> new int[] { 5283 };",
        "                case 5296 -> new int[] { 5283 };",
        "                case 5299 -> new int[] { 5283 };",
        "                case 5319 -> new int[] { 5340, 4479 };",
        "                case 5320 -> new int[] { 5340, 4479 };",
        "                case 5321 -> new int[] { 5340, 4479 };",
        "                case 5322 -> new int[] { 5340, 4479 };",
        "                case 5323 -> new int[] { 5340, 4479 };",
        "                case 5324 -> new int[] { 5340, 4479 };",
        "                case 5325 -> new int[] { 5340, 4479 };",
        "                case 5326 -> new int[] { 5340, 4479 };",
        "                case 5327 -> new int[] { 5340, 4479 };",
        "                case 5330 -> new int[] { 5340, 4479 };",
        "                case 5331 -> new int[] { 5340, 4479 };",
        "                case 5332 -> new int[] { 5340 };",
        "                case 5333 -> new int[] { 5340, 4479 };",
        "                case 5334 -> new int[] { 5341 };",
        "                case 5335 -> new int[] { 5336 };",
        "                case 5337 -> new int[] { 5409 };",
        "                case 5344 -> new int[] { 5409 };",
        "                case 5351 -> new int[] { 5340, 4479 };",
        "                case 5352 -> new int[] { 4479 };",
        "                case 5359 -> new int[] { 5418 };",
        "                case 5360 -> new int[] { 5419 };",
        "                case 5361 -> new int[] { 5418 };",
        "                case 5374 -> new int[] { 5373 };",
        "                case 5375 -> new int[] { 5373 };",
        "                case 5376 -> new int[] { 5373 };",
        "                case 5377 -> new int[] { 5373 };",
        "                case 5396 -> new int[] { 5419 };",
        "                case 5405 -> new int[] { 5409 };",
        "                case 5406 -> new int[] { 5409 };",
        "                case 5420 -> new int[] { 5418 };",
        "                case 5421 -> new int[] { 5419 };",
        "                case 5436 -> new int[] { 5437 };",
        "                case 6021 -> new int[] { 6020 };",
        "                case 6186 -> new int[] { 6185 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"Scope\" -> switch (value) {",
        "                case 5 -> new int[] { 5345 };",
        "                case 6 -> new int[] { 4479 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"GroupOperation\" -> switch (value) {",
        "                case 0 -> new int[] { 6, 63, 64 };",
        "                case 1 -> new int[] { 6, 63, 64 };",
        "                case 2 -> new int[] { 6, 63, 64 };",
        "                case 3 -> new int[] { 67 };",
        "                case 6 -> new int[] { 5297 };",
        "                case 7 -> new int[] { 5297 };",
        "                case 8 -> new int[] { 5297 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"KernelEnqueueFlags\" -> switch (value) {",
        "                case 0 -> new int[] { 6 };",
        "                case 1 -> new int[] { 6 };",
        "                case 2 -> new int[] { 6 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"RayQueryIntersection\" -> switch (value) {",
        "                case 0 -> new int[] { 4472 };",
        "                case 1 -> new int[] { 4472 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"RayQueryCommittedIntersectionType\" -> switch (value) {",
        "                case 0 -> new int[] { 4472 };",
        "                case 1 -> new int[] { 4472 };",
        "                case 2 -> new int[] { 4472 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"RayQueryCandidateIntersectionType\" -> switch (value) {",
        "                case 0 -> new int[] { 4472 };",
        "                case 1 -> new int[] { 4472 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"CooperativeMatrixLayout\" -> switch (value) {",
        "                case 4202 -> new int[] { 4201 };",
        "                case 4203 -> new int[] { 4201 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"TensorAddressingOperands\" -> switch (value) {",
        "                case 1 -> new int[] { 5433 };",
        "                case 2 -> new int[] { 5434 };",
        "                case 4 -> new int[] { 5447 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"InitializationModeQualifier\" -> switch (value) {",
        "                case 0 -> new int[] { 6189 };",
        "                case 1 -> new int[] { 6189 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"LoadCacheControl\" -> switch (value) {",
        "                case 0 -> new int[] { 6441 };",
        "                case 1 -> new int[] { 6441 };",
        "                case 2 -> new int[] { 6441 };",
        "                case 3 -> new int[] { 6441 };",
        "                case 4 -> new int[] { 6441 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"StoreCacheControl\" -> switch (value) {",
        "                case 0 -> new int[] { 6441 };",
        "                case 1 -> new int[] { 6441 };",
        "                case 2 -> new int[] { 6441 };",
        "                case 3 -> new int[] { 6441 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"NamedMaximumNumberOfRegisters\" -> switch (value) {",
        "                case 0 -> new int[] { 6460 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"MatrixMultiplyAccumulateOperands\" -> switch (value) {",
        "                case 16384 -> new int[] { 6209 };",
        "                case 32768 -> new int[] { 6209 };",
        "                case 65536 -> new int[] { 6209 };",
        "                case 131072 -> new int[] { 6209 };",
        "                case 262144 -> new int[] { 6210 };",
        "                case 524288 -> new int[] { 6210 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"FPEncoding\" -> switch (value) {",
        "                case 0 -> new int[] { 5116 };",
        "                case 4214 -> new int[] { 4212 };",
        "                case 4215 -> new int[] { 4212 };",
        "                case 4223 -> new int[] { 4228 };",
        "                case 4224 -> new int[] { 4228 };",
        "                case 4225 -> new int[] { 4229 };",
        "                case 4226 -> new int[] { 4230 };",
        "                case 4227 -> new int[] { 4231 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            case \"TensorOperands\" -> switch (value) {",
        "                case 0 -> new int[] { 4174 };",
        "                case 1 -> new int[] { 4174 };",
        "                case 2 -> new int[] { 4174 };",
        "                case 4 -> new int[] { 4174 };",
        "                case 8 -> new int[] { 4174 };",
        "                case 16 -> new int[] { 4174 };",
        "                default -> EMPTY_CAPABILITIES;",
        "            };",
        "            default -> EMPTY_CAPABILITIES;",
        "        };",
        "    }",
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
