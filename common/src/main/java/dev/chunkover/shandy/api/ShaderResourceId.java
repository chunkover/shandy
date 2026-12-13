package dev.chunkover.shandy.api;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Stable, loader-neutral identifier for a Shandy-owned shader resource.
 *
 * <p>The namespace and path are deliberately independent of Minecraft's
 * resource-location classes so this type remains usable by common consumers.
 * Paths are relative resource paths; traversal and absolute paths are rejected.</p>
 */
public record ShaderResourceId(String namespace, String path) {
    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_.-]+");
    private static final Pattern PATH = Pattern.compile("[a-z0-9/._-]+");

    public ShaderResourceId {
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(path, "path");

        if (!NAMESPACE.matcher(namespace).matches()) {
            throw new IllegalArgumentException("Invalid shader namespace: " + namespace);
        }
        if (path.isBlank()
                || path.startsWith("/")
                || path.endsWith("/")
                || !PATH.matcher(path).matches()
                || path.contains("//")
                || path.equals(".")
                || path.equals("..")
                || path.startsWith("../")
                || path.contains("/../")
                || path.endsWith("/..")
                || path.startsWith("./")
                || path.contains("/./")
                || path.endsWith("/.")) {
            throw new IllegalArgumentException("Invalid shader resource path: " + path);
        }
    }

    @Override
    public String toString() {
        return namespace + ":" + path;
    }

    public static ShaderResourceId parse(String value) {
        Objects.requireNonNull(value, "value");
        int separator = value.indexOf(':');
        if (separator <= 0 || separator != value.lastIndexOf(':') || separator == value.length() - 1) {
            throw new IllegalArgumentException("Shader resource id must use namespace:path syntax");
        }
        return new ShaderResourceId(value.substring(0, separator), value.substring(separator + 1));
    }
}
