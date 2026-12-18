package dev.chunkover.shandy.runtime;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Owns at most one resource lease for each descriptor binding.
 *
 * <p>Callers must serialize access on the descriptor set's owning thread.
 * Cleanup failures are returned so callers can preserve the primary operation
 * result while still reporting every failed release.
 */
public final class DescriptorBindingLeaseSet {
    private final Map<Integer, AutoCloseable> leases = new LinkedHashMap<>();

    /**
     * Transfers {@code lease} to {@code binding}, releasing the previous lease.
     * If the same lease instance is already installed, ownership is unchanged.
     *
     * @return a cleanup failure from the previous lease, if any
     */
    public Throwable replace(int binding, AutoCloseable lease) {
        Objects.requireNonNull(lease, "lease");
        AutoCloseable previous = leases.put(binding, lease);
        return previous == lease ? null : closeLease(previous);
    }

    /** Removes and releases the lease currently owned by {@code binding}. */
    public Throwable clear(int binding) {
        return closeLease(leases.remove(binding));
    }

    /** Releases all remaining leases in reverse installation order. */
    public Throwable closeAll() {
        Throwable failure = null;
        var entries = new ArrayList<>(leases.entrySet());
        // Detach the current ownership set before invoking user cleanup code.
        // A reentrant close callback may install a new lease; it must not be
        // silently erased by this closeAll invocation.
        leases.clear();
        for (int i = entries.size() - 1; i >= 0; i--) {
            failure = append(failure, closeLease(entries.get(i).getValue()));
        }
        return failure;
    }

    private static Throwable closeLease(AutoCloseable lease) {
        if (lease == null) return null;
        try {
            lease.close();
            return null;
        } catch (Exception | Error failure) {
            return failure;
        }
    }

    private static Throwable append(Throwable failure, Throwable next) {
        if (next == null) return failure;
        if (failure == null) return next;
        if (failure != next) failure.addSuppressed(next);
        return failure;
    }
}
