package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ComputePipelineDescriptor;
import dev.chunkover.shandy.api.ShaderStage;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Validates the literal GLSL compute local-size declaration against Shandy's
 * pipeline descriptor.
 *
 * <p>The validator intentionally accepts only explicit positive integer
 * literals for local_size_x/y/z. Macro expressions and specialization IDs
 * need a compiler/reflection-backed resolver and are reported as unsupported
 * rather than guessed.</p>
 */
public final class ComputeShaderValidator {
    private static final Pattern LOCAL_SIZE_LAYOUT = Pattern.compile(
            "\\blayout\\s*\\(([^)]*)\\)\\s*in\\s*;");
    private static final Pattern ASSIGNMENT = Pattern.compile(
            "^\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*=\\s*([A-Za-z0-9_]+)\\s*$");
    private static final Pattern INTEGER_LITERAL = Pattern.compile("^[0-9]+[uU]?$");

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
        Matcher matcher = LOCAL_SIZE_LAYOUT.matcher(uncommented);
        List<String> layouts = new ArrayList<>();
        while (matcher.find()) layouts.add(matcher.group(1));
        if (layouts.isEmpty()) {
            return failure(Code.MISSING_LOCAL_SIZE, "No explicit compute local-size layout was found");
        }
        if (layouts.size() != 1) {
            return failure(Code.MULTIPLE_LOCAL_SIZE_LAYOUTS,
                    "Expected exactly one compute local-size layout, found " + layouts.size());
        }

        Integer[] dimensions = new Integer[3];
        String[] names = {"local_size_x", "local_size_y", "local_size_z"};
        for (String entry : layouts.getFirst().split(",")) {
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
            String value = assignment.group(2);
            if (!INTEGER_LITERAL.matcher(value).matches()) {
                return failure(Code.NON_LITERAL_DIMENSION,
                        name + " must use a positive integer literal; expressions and specialization IDs are unsupported");
            }
            try {
                String digits = value.replaceFirst("[uU]$", "");
                dimensions[index] = Integer.parseInt(digits);
            } catch (NumberFormatException overflow) {
                return failure(Code.INVALID_DIMENSION, name + " is outside the supported integer range");
            }
            if (dimensions[index] <= 0) {
                return failure(Code.INVALID_DIMENSION, name + " must be positive");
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
