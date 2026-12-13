package dev.chunkover.shandy.api;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Result of resolving every effect in a declarative pipeline to a bundled
 * shader program. Resolution is all-or-nothing; unsupported effects are
 * reported rather than silently omitted.
 */
public record EffectResolution(Optional<EffectPlan> plan, List<String> unsupportedEffectIds) {
    public EffectResolution {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(unsupportedEffectIds, "unsupportedEffectIds");
        plan = Objects.requireNonNull(plan, "plan");
        unsupportedEffectIds = List.copyOf(unsupportedEffectIds);
        if (unsupportedEffectIds.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Unsupported effect IDs must not contain null");
        }
        if (plan.isPresent() != unsupportedEffectIds.isEmpty()) {
            throw new IllegalArgumentException("A plan is present exactly when all effects resolve");
        }
    }

    public boolean successful() {
        return plan.isPresent();
    }
}
