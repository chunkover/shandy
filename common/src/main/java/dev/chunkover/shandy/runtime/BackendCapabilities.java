package dev.chunkover.shandy.runtime;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable snapshot of capabilities verified for one backend instance.
 */
public record BackendCapabilities(Set<RenderCapability> supported) {
    public BackendCapabilities {
        Objects.requireNonNull(supported, "supported");
        if (supported.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Capabilities must not contain null");
        }

        supported = supported.isEmpty()
                ? Set.of()
                : Collections.unmodifiableSet(EnumSet.copyOf(supported));
    }

    public static BackendCapabilities none() {
        return new BackendCapabilities(Set.of());
    }

    public static BackendCapabilities of(RenderCapability... capabilities) {
        Objects.requireNonNull(capabilities, "capabilities");
        EnumSet<RenderCapability> values = EnumSet.noneOf(RenderCapability.class);
        Collections.addAll(values, capabilities);
        return new BackendCapabilities(values);
    }

    public boolean supports(RenderCapability capability) {
        return supported.contains(Objects.requireNonNull(capability, "capability"));
    }

    public boolean supportsAll(Collection<RenderCapability> required) {
        Objects.requireNonNull(required, "required");
        return supported.containsAll(required);
    }
}
