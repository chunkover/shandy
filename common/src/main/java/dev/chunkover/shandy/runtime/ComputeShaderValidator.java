package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ComputePipelineDescriptor;
import dev.chunkover.shandy.api.ShaderStage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Validates the GLSL compute local-size declaration against Shandy's pipeline
 * descriptor.
 *
 * <p>Literal values and preceding object-like integer macros are supported.
 * Macro expressions are evaluated with checked integer arithmetic; function-like
 * macros, specialization IDs, and unsupported preprocessor constructs fail
 * closed rather than being guessed. This is deliberately not a GLSL compiler.</p>
 */
public final class ComputeShaderValidator {
    private static final Pattern LAYOUT_START = Pattern.compile("\\blayout\\s*\\(");
    private static final Pattern ASSIGNMENT = Pattern.compile(
            "^\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*=\\s*(.*?)\\s*$");
    private static final Pattern DIRECTIVE = Pattern.compile(
            "(?m)^\\s*#\\s*([A-Za-z_][A-Za-z0-9_]*)\\b([^\\r\\n]*)");
    private static final Pattern MACRO_NAME = Pattern.compile(
            "^\\s*([A-Za-z_][A-Za-z0-9_]*)(.*)$");

    private ComputeShaderValidator() {}

    public static Result validate(
            ShaderProgramPreprocessor.StageSource source,
            ComputePipelineDescriptor descriptor
    ) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(descriptor, "descriptor");
        if (source.stage() != ShaderStage.COMPUTE) {
            return failure(Code.WRONG_SHADER_STAGE, "Expected a COMPUTE shader source");
        }

        String uncommented = stripComments(source.source());
        Matcher matcher = LAYOUT_START.matcher(uncommented);
        List<LayoutMatch> layouts = new ArrayList<>();
        while (matcher.find()) {
            int bodyStart = matcher.end();
            int nesting = 1;
            int closing = -1;
            for (int index = bodyStart; index < uncommented.length(); index++) {
                char current = uncommented.charAt(index);
                if (current == '(') nesting++;
                else if (current == ')' && --nesting == 0) {
                    closing = index;
                    break;
                }
            }
            if (closing < 0) continue;
            int suffix = closing + 1;
            while (suffix < uncommented.length() && Character.isWhitespace(uncommented.charAt(suffix))) suffix++;
            if (!uncommented.startsWith("in", suffix)) continue;
            suffix += 2;
            if (suffix < uncommented.length()
                    && (Character.isLetterOrDigit(uncommented.charAt(suffix)) || uncommented.charAt(suffix) == '_')) {
                continue;
            }
            while (suffix < uncommented.length() && Character.isWhitespace(uncommented.charAt(suffix))) suffix++;
            if (suffix < uncommented.length() && uncommented.charAt(suffix) == ';') {
                layouts.add(new LayoutMatch(uncommented.substring(bodyStart, closing), matcher.start()));
            }
        }
        if (layouts.isEmpty()) {
            return failure(Code.MISSING_LOCAL_SIZE, "No explicit compute local-size layout was found");
        }
        if (layouts.size() != 1) {
            return failure(Code.MULTIPLE_LOCAL_SIZE_LAYOUTS,
                    "Expected exactly one compute local-size layout, found " + layouts.size());
        }

        LayoutMatch layout = layouts.getFirst();
        MacroTable macros = macrosBefore(uncommented.substring(0, layout.start()));
        Integer[] dimensions = new Integer[3];
        String[] names = {"local_size_x", "local_size_y", "local_size_z"};
        for (String entry : layout.body().split(",")) {
            Matcher assignment = ASSIGNMENT.matcher(entry);
            if (!assignment.matches()) {
                return failure(Code.INVALID_LAYOUT_ENTRY, "Invalid compute layout entry: " + entry.trim());
            }
            String name = assignment.group(1);
            int index = dimensionIndex(name);
            if (index < 0) continue;
            if (dimensions[index] != null) {
                return failure(Code.DUPLICATE_DIMENSION, "Duplicate " + name + " declaration");
            }

            try {
                long evaluated = new IntegerExpression(
                        assignment.group(2), macros, new HashSet<>(), 0).evaluate();
                if (evaluated <= 0 || evaluated > Integer.MAX_VALUE) {
                    return failure(Code.INVALID_DIMENSION,
                            name + " must resolve to a positive 32-bit integer");
                }
                dimensions[index] = (int) evaluated;
            } catch (ExpressionException | ArithmeticException invalid) {
                return failure(Code.NON_LITERAL_DIMENSION,
                        name + " is not a supported integer constant expression: " + invalid.getMessage());
            }
        }

        for (int i = 0; i < dimensions.length; i++) {
            if (dimensions[i] == null) {
                return failure(Code.MISSING_DIMENSION, "Compute layout must explicitly declare " + names[i]);
            }
        }

        var declared = descriptor.workgroupSize();
        if (dimensions[0] != declared.x() || dimensions[1] != declared.y()
                || dimensions[2] != declared.z()) {
            return failure(Code.WORKGROUP_SIZE_MISMATCH,
                    "GLSL local size (" + dimensions[0] + ", " + dimensions[1] + ", " + dimensions[2]
                            + ") does not match descriptor (" + declared.x() + ", " + declared.y()
                            + ", " + declared.z() + ")");
        }
        return new Result(Optional.of(new WorkgroupSize(
                dimensions[0], dimensions[1], dimensions[2])), Optional.empty());
    }

    private static MacroTable macrosBefore(String source) {
        Map<String, String> definitions = new HashMap<>();
        Set<String> functionLike = new HashSet<>();
        Set<String> conditional = new HashSet<>();
        Matcher directives = DIRECTIVE.matcher(joinDirectiveContinuations(source));
        int conditionalDepth = 0;
        while (directives.find()) {
            String kind = directives.group(1);
            String payload = directives.group(2).trim();
            if ("if".equals(kind) || "ifdef".equals(kind) || "ifndef".equals(kind)) {
                conditionalDepth++;
                continue;
            }
            if ("endif".equals(kind)) {
                conditionalDepth = Math.max(0, conditionalDepth - 1);
                continue;
            }
            if (!"define".equals(kind) && !"undef".equals(kind)) continue;
            Matcher name = MACRO_NAME.matcher(payload);
            if (!name.matches()) continue;
            String macroName = name.group(1);
            String replacement = name.group(2);
            if (conditionalDepth > 0) {
                definitions.remove(macroName);
                functionLike.remove(macroName);
                conditional.add(macroName);
            } else if ("undef".equals(kind)) {
                definitions.remove(macroName);
                functionLike.remove(macroName);
                conditional.remove(macroName);
            } else if (replacement.startsWith("(")) {
                // In C/GLSL preprocessing, no whitespace before '(' means a function-like macro.
                definitions.remove(macroName);
                functionLike.add(macroName);
                conditional.remove(macroName);
            } else {
                functionLike.remove(macroName);
                conditional.remove(macroName);
                // An empty object-like redefinition replaces any previous value too.
                // Keep it as an empty expansion so stale earlier values cannot leak through.
                definitions.put(macroName, replacement.trim());
            }
        }
        return new MacroTable(Map.copyOf(definitions), Set.copyOf(functionLike), Set.copyOf(conditional));
    }

    private static String joinDirectiveContinuations(String source) {
        return source.replaceAll("\\\\\r?\n[ \t]*", " ");
    }

    private static int dimensionIndex(String name) {
        return switch (name) {
            case "local_size_x" -> 0;
            case "local_size_y" -> 1;
            case "local_size_z" -> 2;
            default -> -1;
        };
    }

    /** Removes comments and quoted string contents while preserving line breaks. */
    private static String stripComments(String source) {
        StringBuilder result = new StringBuilder(source.length());
        boolean line = false, block = false, string = false, escaped = false;
        for (int i = 0; i < source.length(); i++) {
            char current = source.charAt(i);
            char next = i + 1 < source.length() ? source.charAt(i + 1) : '\0';
            if (line) {
                if (current == '\n') { line = false; result.append('\n'); }
                else result.append(' ');
            } else if (block) {
                if (current == '*' && next == '/') {
                    result.append("  "); i++; block = false;
                } else {
                    result.append(current == '\n' ? '\n' : ' ');
                }
            } else if (string) {
                result.append(current == '\n' ? '\n' : ' ');
                if (escaped) escaped = false;
                else if (current == '\\') escaped = true;
                else if (current == '"') string = false;
            } else if (current == '/' && next == '/') {
                result.append("  "); i++; line = true;
            } else if (current == '/' && next == '*') {
                result.append("  "); i++; block = true;
            } else {
                result.append(current);
                if (current == '"') string = true;
            }
        }
        return result.toString();
    }

    private static Result failure(Code code, String message) {
        return new Result(Optional.empty(), Optional.of(new Diagnostic(code, message)));
    }

    private record LayoutMatch(String body, int start) {}
    private record MacroTable(Map<String, String> definitions, Set<String> functionLike, Set<String> conditional) {}

    /**
     * Small checked integer-expression evaluator for object-like GLSL macros.
     * It intentionally supports arithmetic only, avoiding accidental acceptance
     * of arbitrary preprocessor or compiler-specific expressions.
     */
    private static final class IntegerExpression {
        private final String input;
        private final MacroTable macros;
        private final Set<String> expansionStack;
        private final int depth;
        private int cursor;

        private IntegerExpression(String input, MacroTable macros, Set<String> expansionStack, int depth) {
            this.input = input;
            this.macros = macros;
            this.expansionStack = expansionStack;
            this.depth = depth;
        }

        long evaluate() {
            long value = expression();
            whitespace();
            if (cursor != input.length()) throw error("unexpected token near '" + input.substring(cursor) + "'");
            return value;
        }

        private long expression() {
            return bitwiseOr();
        }

        private long bitwiseOr() {
            long value = bitwiseXor();
            while (takeSingle('|')) value |= bitwiseXor();
            return value;
        }

        private long bitwiseXor() {
            long value = bitwiseAnd();
            while (takeSingle('^')) value ^= bitwiseAnd();
            return value;
        }

        private long bitwiseAnd() {
            long value = shift();
            while (takeSingle('&')) value &= shift();
            return value;
        }

        private long shift() {
            long value = additive();
            while (true) {
                whitespace();
                if (takeOperator("<<")) {
                    long distance = additive();
                    if (distance < 0 || distance > 31) throw error("left shift distance is outside 0..31");
                    value = Math.multiplyExact(value, 1L << distance);
                } else if (takeOperator(">>")) {
                    long distance = additive();
                    if (distance < 0 || distance > 31) throw error("right shift distance is outside 0..31");
                    value >>= (int) distance;
                } else return value;
            }
        }

        private long additive() {
            long value = term();
            while (true) {
                whitespace();
                if (take('+')) value = Math.addExact(value, term());
                else if (take('-')) value = Math.subtractExact(value, term());
                else return value;
            }
        }

        private long term() {
            long value = unary();
            while (true) {
                whitespace();
                if (take('*')) value = Math.multiplyExact(value, unary());
                else if (take('/')) {
                    long divisor = unary();
                    if (divisor == 0) throw error("division by zero");
                    if (value == Long.MIN_VALUE && divisor == -1) throw error("integer overflow");
                    value /= divisor;
                } else if (take('%')) {
                    long divisor = unary();
                    if (divisor == 0) throw error("remainder by zero");
                    value %= divisor;
                } else return value;
            }
        }

        private long unary() {
            whitespace();
            if (take('+')) return unary();
            if (take('-')) return Math.negateExact(unary());
            if (take('~')) return ~unary();
            return primary();
        }

        private long primary() {
            whitespace();
            if (take('(')) {
                long value = expression();
                whitespace();
                if (!take(')')) throw error("missing closing parenthesis");
                return value;
            }
            if (cursor >= input.length()) throw error("expected an integer value");
            char current = input.charAt(cursor);
            if (Character.isDigit(current)) return number();
            if (isIdentifierStart(current)) return identifier();
            throw error("expected an integer literal, macro, or parenthesized expression");
        }

        private long number() {
            int start = cursor;
            if (cursor + 1 < input.length() && input.charAt(cursor) == '0'
                    && (input.charAt(cursor + 1) == 'x' || input.charAt(cursor + 1) == 'X')) {
                cursor += 2;
                int digits = cursor;
                while (cursor < input.length() && isHex(input.charAt(cursor))) cursor++;
                if (cursor == digits) throw error("hexadecimal literal has no digits");
                int endDigits = cursor;
                consumeUnsignedSuffix();
                return parseLong(input.substring(digits, endDigits), 16);
            }
            while (cursor < input.length() && Character.isDigit(input.charAt(cursor))) cursor++;
            int endDigits = cursor;
            consumeUnsignedSuffix();
            String literal = input.substring(start, endDigits);
            int radix = literal.length() > 1 && literal.charAt(0) == '0' ? 8 : 10;
            String digits = radix == 8 ? literal.substring(1) : literal;
            if (digits.isEmpty()) return 0;
            return parseLong(digits, radix);
        }

        private void consumeUnsignedSuffix() {
            if (cursor < input.length() && (input.charAt(cursor) == 'u' || input.charAt(cursor) == 'U')) cursor++;
        }

        private long parseLong(String digits, int radix) {
            try {
                return Long.parseLong(digits, radix);
            } catch (NumberFormatException invalid) {
                throw error("integer literal is outside the supported 64-bit range");
            }
        }

        private long identifier() {
            int start = cursor++;
            while (cursor < input.length() && isIdentifierPart(input.charAt(cursor))) cursor++;
            String name = input.substring(start, cursor);
            String replacement = macros.definitions().get(name);
            if (replacement == null) {
                if (macros.conditional().contains(name)) throw error("macro '" + name + "' is conditionally defined");
                if (macros.functionLike().contains(name)) throw error("function-like macro '" + name + "' is unsupported");
                throw error("undefined integer macro '" + name + "'");
            }
            if (depth >= 64) throw error("macro expansion depth exceeded");
            if (!expansionStack.add(name)) throw error("recursive macro expansion involving '" + name + "'");
            try {
                return new IntegerExpression(replacement, macros, expansionStack, depth + 1).evaluate();
            } finally {
                expansionStack.remove(name);
            }
        }

        private void whitespace() {
            while (cursor < input.length() && Character.isWhitespace(input.charAt(cursor))) cursor++;
        }

        private boolean takeSingle(char expected) {
            whitespace();
            if (cursor >= input.length() || input.charAt(cursor) != expected) return false;
            if (cursor + 1 < input.length() && input.charAt(cursor + 1) == expected) return false;
            cursor++;
            return true;
        }

        private boolean takeOperator(String operator) {
            whitespace();
            if (!input.startsWith(operator, cursor)) return false;
            cursor += operator.length();
            return true;
        }

        private boolean take(char expected) {
            if (cursor < input.length() && input.charAt(cursor) == expected) {
                cursor++;
                return true;
            }
            return false;
        }

        private ExpressionException error(String message) {
            return new ExpressionException(message);
        }

        private static boolean isIdentifierStart(char value) {
            return value == '_' || Character.isLetter(value);
        }

        private static boolean isIdentifierPart(char value) {
            return value == '_' || Character.isLetterOrDigit(value);
        }

        private static boolean isHex(char value) {
            return Character.digit(value, 16) >= 0;
        }
    }

    private static final class ExpressionException extends RuntimeException {
        private ExpressionException(String message) { super(message); }
    }

    public enum Code {
        WRONG_SHADER_STAGE,
        MISSING_LOCAL_SIZE,
        MULTIPLE_LOCAL_SIZE_LAYOUTS,
        INVALID_LAYOUT_ENTRY,
        DUPLICATE_DIMENSION,
        NON_LITERAL_DIMENSION,
        INVALID_DIMENSION,
        MISSING_DIMENSION,
        WORKGROUP_SIZE_MISMATCH
    }

    public record WorkgroupSize(int x, int y, int z) {
        public WorkgroupSize {
            if (x <= 0 || y <= 0 || z <= 0) {
                throw new IllegalArgumentException("Validated workgroup dimensions must be positive");
            }
        }
    }

    public record Diagnostic(Code code, String message) {
        public Diagnostic {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(message, "message");
        }
    }

    public record Result(Optional<WorkgroupSize> workgroupSize, Optional<Diagnostic> diagnostic) {
        public Result {
            Objects.requireNonNull(workgroupSize, "workgroupSize");
            Objects.requireNonNull(diagnostic, "diagnostic");
            if (workgroupSize.isPresent() == diagnostic.isPresent()) {
                throw new IllegalArgumentException("Validation result must contain either a size or a diagnostic");
            }
        }

        public boolean successful() { return workgroupSize.isPresent(); }
    }
}
