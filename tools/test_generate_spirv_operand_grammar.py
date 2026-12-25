import json
import tempfile
import unittest
from pathlib import Path

import generate_spirv_operand_grammar as generator


class OperandGrammarGeneratorTests(unittest.TestCase):
    def write_grammar(self, directory: str, *, revision: int = 9) -> Path:
        grammar = {
            "major_version": 1,
            "minor_version": 6,
            "revision": revision,
            "operand_kinds": [
                {"kind": "IdRef", "category": "Id"},
                {"kind": "IdScope", "category": "Id"},
                {"kind": "IdMemorySemantics", "category": "Id"},
                {
                    "kind": "MemoryAccess",
                    "category": "BitEnum",
                    "enumerants": [
                        {"enumerant": "None", "value": "0"},
                        {"enumerant": "Volatile", "value": "1"},
                    ],
                },
                {"kind": "LiteralInteger", "category": "Literal"},
                {
                    "kind": "ExecutionMode",
                    "category": "ValueEnum",
                    "enumerants": [
                        {
                            "enumerant": "LocalSize",
                            "value": "17",
                            "parameters": [
                                {"kind": "LiteralInteger"},
                                {"kind": "LiteralInteger"},
                                {"kind": "LiteralInteger"},
                            ],
                        }
                    ],
                },
                {
                    "kind": "PairIdRefLiteralInteger",
                    "category": "Composite",
                    "bases": ["IdRef", "LiteralInteger"],
                },
                {
                    "kind": "PairIdRefIdRef",
                    "category": "Composite",
                    "bases": ["IdRef", "IdRef"],
                },
                {
                    "kind": "Capability",
                    "category": "ValueEnum",
                    "enumerants": [
                        {"enumerant": "Matrix", "value": "0"},
                        {"enumerant": "Shader", "value": "1", "capabilities": ["Matrix"]},
                        {"enumerant": "Geometry", "value": "2", "capabilities": ["Shader"]}
                    ],
                },
                {
                    "kind": "FunctionControl",
                    "category": "BitEnum",
                    "enumerants": [
                        {"enumerant": "None", "value": "0"},
                        {"enumerant": "Inline", "value": "1"},
                    ],
                },
            ],
            "instructions": [
                {
                    "opname": "OpAccessChain",
                    "opcode": 65,
                    "operands": [
                        {"kind": "IdResultType"},
                        {"kind": "IdResult"},
                        {"kind": "IdRef"},
                        {"kind": "IdRef", "quantifier": "*"},
                    ],
                },
                {
                    "opname": "OpLoad",
                    "opcode": 61,
                    "operands": [
                        {"kind": "IdResultType"},
                        {"kind": "IdResult"},
                        {"kind": "IdRef"},
                        {"kind": "MemoryAccess", "quantifier": "?"},
                    ],
                },
                {
                    "opname": "OpStore",
                    "opcode": 62,
                    "operands": [
                        {"kind": "IdRef"},
                        {"kind": "IdRef"},
                        {"kind": "MemoryAccess", "quantifier": "?"},
                    ],
                },
                {
                    "opname": "OpCooperativeMatrixLoadKHR",
                    "opcode": 4457,
                    "operands": [
                        {"kind": "IdResultType"},
                        {"kind": "IdResult"},
                        {"kind": "IdRef"},
                        {"kind": "IdRef"},
                        {"kind": "IdRef", "quantifier": "?"},
                        {"kind": "MemoryAccess", "quantifier": "?"},
                    ],
                },
                {
                    "opname": "OpGroupMemberDecorate",
                    "opcode": 75,
                    "operands": [
                        {"kind": "IdRef"},
                        {"kind": "PairIdRefLiteralInteger", "quantifier": "*"},
                    ],
                },
                {
                    "opname": "OpExecutionMode",
                    "opcode": 16,
                    "operands": [
                        {"kind": "IdRef"},
                        {"kind": "ExecutionMode"},
                        {"kind": "IdScope"},
                        {"kind": "IdMemorySemantics"},
                    ],
                },
            ],
        }
        path = Path(directory) / "spirv.core.grammar.json"
        path.write_text(json.dumps(grammar), encoding="utf-8")
        return path

    def test_generates_result_prefix_and_repeated_operands(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            generated = generator.generate(self.write_grammar(directory), supported_opcodes={16, 65, 75})
        self.assertIn(
            'case 65 -> new InstructionLayout(3, new String[] { "IdRef", "IdRef*" });',
            generated,
        )
        self.assertIn(
            'case 75 -> new InstructionLayout(1, new String[] { "IdRef", "PairIdRefLiteralInteger*" });',
            generated,
        )

    def test_generates_id_operand_word_indices(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            generated = generator.generate(
                self.write_grammar(directory), supported_opcodes={16, 65, 75}
            )
        self.assertIn('case 16 -> switch (kind) {', generated)
        self.assertIn('case "IdScope" -> new int[] { 3 };', generated)
        self.assertIn('case "IdMemorySemantics" -> new int[] { 4 };', generated)
        self.assertIn("static int[] instructionIdOperandIndices(int opcode, String kind)", generated)
    def test_generates_fixed_memory_access_operand_positions(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            generated = generator.generate(
                self.write_grammar(directory), supported_opcodes={16, 65, 75}
            )
        self.assertIn("static int[] instructionMemoryAccessOperandIndices(int opcode)", generated)
        self.assertIn("case 61 -> new int[] { 4 };", generated)
        self.assertIn("case 62 -> new int[] { 3 };", generated)
        # The optional stride makes the KHR matrix mask position dynamic.
        self.assertNotIn("case 4457 ->", generated)

    def test_generates_value_enum_parameters(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            generated = generator.generate(self.write_grammar(directory), supported_opcodes={16, 65, 75})
        self.assertIn('case 17 -> new String[] { "LiteralInteger", "LiteralInteger", "LiteralInteger" };',
                      generated)

    def test_generates_bit_enum_masks_without_zero_entry(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            generated = generator.generate(self.write_grammar(directory), supported_opcodes={16, 65, 75})
        self.assertIn('new int[] { 1 }', generated)
        self.assertIn('new String[][] { EMPTY }', generated)


    def test_generates_capability_dependency_graph(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            generated = generator.generate(self.write_grammar(directory), supported_opcodes={16, 65, 75})
        self.assertIn(
            "case 1 -> new int[] { 0 };",
            generated,
        )
        self.assertIn(
            "case 2 -> new int[] { 1 };",
            generated,
        )
        self.assertIn("static int[] capabilityDependencies(int capability)", generated)

    def test_generation_is_deterministic(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            first = generator.generate(grammar_path, supported_opcodes={16, 65, 75})
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            grammar_path.write_text(
                json.dumps(grammar, indent=2, sort_keys=True),
                encoding="utf-8",
            )
            second = generator.generate(grammar_path, supported_opcodes={16, 65, 75})
        self.assertEqual(first, second)

    def test_rejects_duplicate_capability_names(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            capability = next(
                item for item in grammar["operand_kinds"] if item["kind"] == "Capability"
            )
            capability["enumerants"].append(
                {"enumerant": "Shader", "value": "3"}
            )
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "Duplicate SPIR-V capability enumerant name"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_duplicate_capability_dependencies(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            capability = next(
                item for item in grammar["operand_kinds"] if item["kind"] == "Capability"
            )
            capability["enumerants"][1]["capabilities"] = ["Matrix", "Matrix"]
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "Capability Shader has duplicate dependencies"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_unknown_capability_dependency(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            capability = next(
                item for item in grammar["operand_kinds"] if item["kind"] == "Capability"
            )
            capability["enumerants"][1]["capabilities"] = ["MissingCapability"]
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "Capability Shader references unknown dependency MissingCapability"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_cyclic_capability_dependencies(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            capability = next(
                item for item in grammar["operand_kinds"] if item["kind"] == "Capability"
            )
            capability["enumerants"][0]["capabilities"] = ["Geometry"]
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "Cyclic SPIR-V capability dependency: Matrix -> Geometry -> Shader -> Matrix"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_unknown_composite_base(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            composite = next(
                item for item in grammar["operand_kinds"]
                if item["category"] == "Composite"
            )
            composite["bases"] = ["MissingKind"]
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "Operand kind PairIdRefLiteralInteger references unknown base MissingKind"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_unknown_enumerant_parameter_kind(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            execution_mode = next(
                item for item in grammar["operand_kinds"]
                if item["kind"] == "ExecutionMode"
            )
            execution_mode["enumerants"][0]["parameters"][0]["kind"] = "MissingKind"
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "Enumerant ExecutionMode.LocalSize references unknown operand kind MissingKind"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_unknown_instruction_operand_kind(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            instruction = next(
                item for item in grammar["instructions"] if item["opcode"] == 16
            )
            instruction["operands"][0]["kind"] = "MissingKind"
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "Instruction OpExecutionMode references unknown operand kind MissingKind"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_malformed_enumerant_integer(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            execution_mode = next(
                item for item in grammar["operand_kinds"]
                if item["kind"] == "ExecutionMode"
            )
            execution_mode["enumerants"][0]["value"] = "not-an-integer"
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "Invalid SPIR-V integer value"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_duplicate_enumerant_values(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            execution_mode = next(
                item for item in grammar["operand_kinds"]
                if item["kind"] == "ExecutionMode"
            )
            execution_mode["enumerants"].append(
                {"enumerant": "DuplicateLocalSize", "value": 17}
            )
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit,
                "Duplicate SPIR-V enumerant value in ExecutionMode: LocalSize and DuplicateLocalSize both use 17",
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_duplicate_enumerant_names(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            execution_mode = next(
                item for item in grammar["operand_kinds"]
                if item["kind"] == "ExecutionMode"
            )
            execution_mode["enumerants"].append(
                {"enumerant": "LocalSize", "value": 18}
            )
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "Duplicate SPIR-V enumerant name in ExecutionMode"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_non_single_bit_bit_enum_values(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            function_control = next(
                item for item in grammar["operand_kinds"]
                if item["kind"] == "FunctionControl"
            )
            function_control["enumerants"].append(
                {"enumerant": "InvalidCombinedFlag", "value": "3"}
            )
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit,
                "BitEnum FunctionControl.InvalidCombinedFlag has a value that is not a single bit: 3",
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_alias_collisions(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            execution_mode = next(
                item for item in grammar["operand_kinds"]
                if item["kind"] == "ExecutionMode"
            )
            execution_mode["enumerants"][0]["aliases"] = ["LocalSize"]
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit,
                "Duplicate or conflicting SPIR-V enumerant alias in ExecutionMode: LocalSize",
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_invalid_operand_quantifier(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            grammar["instructions"][0]["operands"][2]["quantifier"] = "+"
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "Instruction OpAccessChain has invalid SPIR-V operand quantifier"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_unsupported_operand_category(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            grammar["operand_kinds"][0]["category"] = "UnknownCategory"
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "Operand kind IdRef has unsupported category UnknownCategory"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_cyclic_composite_operands(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            composites = [
                item for item in grammar["operand_kinds"]
                if item["category"] == "Composite"
            ]
            composites[0]["bases"] = [composites[1]["kind"]]
            composites[1]["bases"] = [composites[0]["kind"]]
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "Cyclic SPIR-V composite operand"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_duplicate_opcode_outside_selected_subset(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            grammar["instructions"].extend([
                {"opname": "OpDuplicateA", "opcode": 999, "operands": []},
                {"opname": "OpDuplicateB", "opcode": 999, "operands": []},
            ])
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "Duplicate SPIR-V instruction opcode 999"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_out_of_range_opcode(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            grammar["instructions"][0]["opcode"] = 65536
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "Instruction OpAccessChain has invalid SPIR-V opcode 65536"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_boolean_grammar_version(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            grammar["major_version"] = True
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "SPIR-V grammar has invalid version fields"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_unpinned_grammar_revision(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar = self.write_grammar(directory, revision=10)
            with self.assertRaises(SystemExit):
                generator.generate(grammar, supported_opcodes={16, 65, 75})

    def test_rejects_missing_selected_opcode(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar = self.write_grammar(directory)
            with self.assertRaisesRegex(SystemExit, "missing selected opcodes"):
                generator.generate(grammar, supported_opcodes={16, 65, 68, 75})


    def test_rejects_boolean_opcode(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            grammar["instructions"][0]["opcode"] = True
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "Instruction OpAccessChain has invalid SPIR-V opcode True"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_non_array_enumerants_on_operand_kind(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            grammar["operand_kinds"][0]["enumerants"] = {}
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "Operand kind IdRef has invalid enumerants list"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_non_value_enum_capability_kind(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            capability = next(
                item for item in grammar["operand_kinds"] if item["kind"] == "Capability"
            )
            capability["category"] = "Literal"
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "Capability operand kind must use the ValueEnum category"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_invalid_json_grammar(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = Path(directory) / "spirv.core.grammar.json"
            grammar_path.write_text("{invalid", encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "Unable to read SPIR-V grammar"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_missing_capability_operand_kind(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            grammar["operand_kinds"] = [
                item for item in grammar["operand_kinds"] if item["kind"] != "Capability"
            ]
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "SPIR-V grammar is missing the Capability operand kind"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_malformed_enumerant_aliases(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            execution_mode = next(
                item for item in grammar["operand_kinds"]
                if item["kind"] == "ExecutionMode"
            )
            execution_mode["enumerants"][0]["aliases"] = "LocalSizeAlias"
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "Enumerant ExecutionMode.LocalSize has invalid aliases"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})


    def test_rejects_non_object_operand_kind(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            grammar["operand_kinds"][0] = None
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "SPIR-V grammar contains an invalid operand kind definition"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_non_string_operand_quantifier(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            grammar["instructions"][0]["operands"][2]["quantifier"] = []
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "Instruction OpAccessChain has invalid SPIR-V operand quantifier"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_malformed_capability_dependencies(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            capability = next(
                item for item in grammar["operand_kinds"] if item["kind"] == "Capability"
            )
            capability["enumerants"][1]["capabilities"] = "Matrix"
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit, "Capability Shader has invalid dependencies"
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})


    def test_accepts_enumerant_capability_requirements(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            execution_mode = next(
                item for item in grammar["operand_kinds"]
                if item["kind"] == "ExecutionMode"
            )
            execution_mode["enumerants"][0]["capabilities"] = ["Shader"]
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            generated = generator.generate(grammar_path, supported_opcodes={16, 65, 75})
        self.assertIn('case 17 -> new String[] { "LiteralInteger", "LiteralInteger", "LiteralInteger" };', generated)

    def test_rejects_malformed_enumerant_capability_requirements(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            execution_mode = next(
                item for item in grammar["operand_kinds"]
                if item["kind"] == "ExecutionMode"
            )
            execution_mode["enumerants"][0]["capabilities"] = "Shader"
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit,
                "Enumerant ExecutionMode.LocalSize has invalid capability requirements",
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_duplicate_enumerant_capability_requirements(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            execution_mode = next(
                item for item in grammar["operand_kinds"]
                if item["kind"] == "ExecutionMode"
            )
            execution_mode["enumerants"][0]["capabilities"] = ["Shader", "Shader"]
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit,
                "Enumerant ExecutionMode.LocalSize has duplicate capability requirements",
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})

    def test_rejects_unknown_enumerant_capability_requirement(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            grammar_path = self.write_grammar(directory)
            grammar = json.loads(grammar_path.read_text(encoding="utf-8"))
            execution_mode = next(
                item for item in grammar["operand_kinds"]
                if item["kind"] == "ExecutionMode"
            )
            execution_mode["enumerants"][0]["capabilities"] = ["MissingCapability"]
            grammar_path.write_text(json.dumps(grammar), encoding="utf-8")
            with self.assertRaisesRegex(
                SystemExit,
                "Enumerant ExecutionMode.LocalSize references unknown capability MissingCapability",
            ):
                generator.generate(grammar_path, supported_opcodes={16, 65, 75})



if __name__ == "__main__":
    unittest.main()
