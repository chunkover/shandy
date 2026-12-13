package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministically expands Shandy GLSL include directives without depending
 * on Minecraft or a particular shader compiler.
 *
 * <p>The supported directive is a complete line of the form
 * {@code #include "namespace:path"}. Include identifiers are absolute
 * {@link ShaderResourceId}s; relative paths and macro-generated includes are
 * deliberately unsupported. The resolver should be one captured immutable
 * shader-source snapshot for the duration of a preprocessing operation.</p>
 */
public final class GlslIncludePreprocessor {
    private static final Pattern INCLUDE = Pattern.compile(
            "^[ \\t]*#include[ \\t]+\\"([^\\"]+)\\"[ \\t]*(?://.*)?$"
    );
    private static final int MAX_INCLUDE_DEPTH = 64;

    private GlslIncludePreprocessor() {
    }

    /**
     * Expands includes in {@code source}. A failed expansion has no source
     * value and contains one or more actionable diagnostics.
     */
    public static Result preprocess(
            ShaderResourceId rootId,
            String source,
            ShaderSource resolver
    ) {
        Objects.requireNonNull(rootId, "rootId");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(resolver, "resolver");

        State state = new State(resolver);
        state.expand(rootId, source, new ArrayList<>(), 0);
        if (!state.diagnostics.isEmpty()) {
            return new Result(Optional.empty(), state.diagnostics, state.sourceMap);
        }
        return new Result(Optional.of(state.output.toString()), List.of(), state.sourceMap);
    }

    public record SourceLocation(int outputLine, ShaderResourceId sourceId, int sourceLine) {
        public SourceLocation {
            if (outputLine < 1 || sourceLine < 1) {
                throw new IllegalArgumentException("Line numbers must be positive");
            }
            Objects.requireNonNull(sourceId, "sourceId");
        }
    }

    public record Diagnostic(Code code, ShaderResourceId sourceId, int line, String message) {
        public Diagnostic {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(sourceId, "sourceId");
            if (line < 1) {
                throw new IllegalArgumentException("line must be positive");
            }
            Objects.requireNonNull(message, "message");
        }
    }

    public enum Code {
        MALFORMED_DIRECTIVE,
        INVALID_RESOURCE_ID,
        MISSING_INCLUDE,
        INCLUDE_CYCLE,
        MAX_DEPTH_EXCEEDED
    }

    public record Result(
            Optional<String> source,
            List<Diagnostic> diagnostics,
            List<SourceLocation> sourceMap
    ) {
        public Result {
            Objects.requireNonNull(source, "source");
            diagnostics = List.copyOf(diagnostics);
            sourceMap = List.copyOf(sourceMap);
            if (source.isPresent() && !diagnostics.isEmpty()) {
                throw new IllegalArgumentException("Successful preprocessing cannot contain diagnostics");
            }
            if (source.isEmpty() && diagnostics.isEmpty()) {
                throw new IllegalArgumentException("Failed preprocessing must contain diagnostics");
            }
        }

        public boolean successful() {
            return source.isPresent();
        }
    }

    private static final class State {
        private final ShaderSource resolver;
        private final StringBuilder output = new StringBuilder();
        private final List<Diagnostic> diagnostics = new ArrayList<>();
        private final List<SourceLocation> sourceMap = new ArrayList<>();

        private State(ShaderSource resolver) {
            this.resolver = resolver;
        }

        private void expand(
                ShaderResourceId currentId,
                String input,
                List<ShaderResourceId> stack,
                int depth
        ) {
            if (depth > MAX_INCLUDE_DEPTH) {
                diagnostics.add(new Diagnostic(
                        Code.MAX_DEPTH_EXCEEDED, currentId, 1,
                        "GLSL include nesting exceeds " + MAX_INCLUDE_DEPTH
                ));
                return;
            }
            if (stack.contains(currentId)) {
                List<ShaderResourceId> cycle = new ArrayList<>(stack);
                cycle.add(currentId);
                diagnostics.add(new Diagnostic(
                        Code.INCLUDE_CYCLE, currentId, 1,
                        "GLSL include cycle: " + String.join(" -> ", cycle.stream().map(Object::toString).toList())
                ));
                return;
            }

            stack.add(currentId);
            String normalized = input.replace("\r\n", "\n").replace('\r', '\n');
            String[] lines = normalized.split("\n", -1);
            int lineCount = lines.length;
            if (normalized.endsWith("\n")) {
                lineCount--;
            }

            for (int index = 0; index < lineCount; index++) {
                String line = lines[index];
                int sourceLine = index + 1;
                boolean hasFollowingLine = index < lineCount - 1 || normalized.endsWith("\n");
                String trimmed = line.stripLeading();

                if (trimmed.startsWith("#include")) {
                    Matcher matcher = INCLUDE.matcher(line);
                    if (!matcher.matches()) {
                        diagnostics.add(new Diagnostic(
                                Code.MALFORMED_DIRECTIVE, currentId, sourceLine,
                                "Expected #include \\"namespace:path\\""
                        ));
                        continue;
                    }

                    ShaderResourceId includeId;
                    try {
                        includeId = ShaderResourceId.parse(matcher.group(1));
                    } catch (IllegalArgumentException exception) {
                        diagnostics.add(new Diagnostic(
                                Code.INVALID_RESOURCE_ID, currentId, sourceLine,
                                "Invalid GLSL include identifier '" + matcher.group(1) + "': " + exception.getMessage()
                        ));
                        continue;
                    }

                    Optional<String> include = resolver.findInclude(includeId);
                    if (include.isEmpty()) {
                        diagnostics.add(new Diagnostic(
                                Code.MISSING_INCLUDE, currentId, sourceLine,
                                "GLSL include not found: " + includeId
                        ));
                        continue;
                    }

                    int before = output.length();
                    expand(includeId, include.get(), stack, depth + 1);
                    if (hasFollowingLine && output.length() > before
                            && output.charAt(output.length() - 1) != '\n') {
                        output.append('\n');
                        sourceMap.add(new SourceLocation(sourceMap.size() + 1, currentId, sourceLine));
                    }
                } else {
                    output.append(line);
                    if (hasFollowingLine) {
                        output.append('\n');
                    }
                    sourceMap.add(new SourceLocation(sourceMap.size() + 1, currentId, sourceLine));
                }
            }
            stack.remove(stack.size() - 1);
        }
    }
}
