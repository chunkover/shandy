package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ShaderResourceId;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * Thread-safe registry of shader programs that should be rebuilt after a
 * resource generation is published.
 *
 * <p>The registry does not own runtimes. A registration supplies the reload
 * operation and remains responsible for closing its runtime. Registration
 * handles remove only the exact entry they created, so an old handle cannot
 * unregister a later replacement.</p>
 */
public final class ShaderProgramRegistry {
    private final Map<ShaderResourceId, Entry> programs = new LinkedHashMap<>();
    private boolean closed;

    /**
     * Registers one program reload operation.
     *
     * @throws IllegalArgumentException if the identifier is already registered
     */
    public synchronized Registration register(
            ShaderResourceId programId,
            Function<ShaderResourceId, CompletableFuture<ShaderPipelineReloader.ReloadResult>> reload
    ) {
        ensureOpen();
        Objects.requireNonNull(programId, "programId");
        Objects.requireNonNull(reload, "reload");
        Entry entry = new Entry(reload);
        if (programs.putIfAbsent(programId, entry) != null) {
            throw new IllegalArgumentException("Shader program is already registered: " + programId);
        }
        return new Registration(programId, entry);
    }

    /** Returns a stable, sorted snapshot of registered program identifiers. */
    public synchronized List<ShaderResourceId> programIds() {
        ensureOpen();
        return programs.keySet().stream().sorted(Comparator.comparing(ShaderResourceId::toString)).toList();
    }

    /**
     * Starts a reload for every currently registered program.
     *
     * <p>The registry snapshots registrations before invoking user callbacks,
     * so callbacks may safely register or unregister programs. Synchronous
     * callback failures are represented in the corresponding outcome and do
     * not prevent other programs from reloading.</p>
     */
    public CompletableFuture<ReloadBatch> reloadAll() {
        List<Map.Entry<ShaderResourceId, Entry>> snapshot;
        synchronized (this) {
            ensureOpen();
            snapshot = new ArrayList<>(programs.entrySet());
        }
        snapshot.sort(Map.Entry.comparingByKey(Comparator.comparing(ShaderResourceId::toString)));

        List<CompletableFuture<ReloadOutcome>> outcomes = new ArrayList<>(snapshot.size());
        for (Map.Entry<ShaderResourceId, Entry> registration : snapshot) {
            ShaderResourceId id = registration.getKey();
            CompletableFuture<ShaderPipelineReloader.ReloadResult> reload;
            try {
                reload = Objects.requireNonNull(
                        registration.getValue().reload.apply(id),
                        "reload operation returned a null future for " + id
                );
            } catch (RuntimeException | Error failure) {
                outcomes.add(CompletableFuture.completedFuture(ReloadOutcome.failed(id, failure)));
                continue;
            }
            outcomes.add(reload.handle((result, failure) -> {
                if (failure != null) {
                    return ReloadOutcome.failed(id, unwrap(failure));
                }
                if (result == null) {
                    return ReloadOutcome.failed(id, new NullPointerException(
                            "reload operation completed with a null result for " + id));
                }
                return ReloadOutcome.completed(id, result);
            }));
        }

        CompletableFuture<?>[] futures = outcomes.toArray(CompletableFuture[]::new);
        return CompletableFuture.allOf(futures).thenApply(ignored ->
                new ReloadBatch(outcomes.stream().map(CompletableFuture::join).toList()));
    }

    /** Removes all registrations. Registered runtimes remain caller-owned. */
    public synchronized void close() {
        if (!closed) {
            closed = true;
            programs.clear();
        }
    }

    private synchronized void unregister(ShaderResourceId id, Entry expected) {
        if (!closed) {
            programs.remove(id, expected);
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Shader program registry is closed");
        }
    }

    private static Throwable unwrap(Throwable failure) {
        Throwable current = failure;
        while ((current instanceof java.util.concurrent.CompletionException
                || current instanceof java.util.concurrent.ExecutionException)
                && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    /** A handle for removing one exact registration. */
    public final class Registration implements AutoCloseable {
        private final ShaderResourceId id;
        private final Entry entry;
        private boolean registrationClosed;

        private Registration(ShaderResourceId id, Entry entry) {
            this.id = id;
            this.entry = entry;
        }

        @Override
        public void close() {
            synchronized (this) {
                if (registrationClosed) {
                    return;
                }
                registrationClosed = true;
            }
            unregister(id, entry);
        }
    }

    private record Entry(
            Function<ShaderResourceId, CompletableFuture<ShaderPipelineReloader.ReloadResult>> reload
    ) {
    }

    public record ReloadBatch(List<ReloadOutcome> outcomes) {
        public ReloadBatch {
            outcomes = List.copyOf(Objects.requireNonNull(outcomes, "outcomes"));
        }

        public long publishedCount() {
            return outcomes.stream().filter(outcome -> outcome.result().map(
                    ShaderPipelineReloader.ReloadResult::published).orElse(false)).count();
        }

        public long failedCount() {
            return outcomes.stream().filter(ReloadOutcome::failed).count();
        }
    }

    public record ReloadOutcome(
            ShaderResourceId programId,
            java.util.Optional<ShaderPipelineReloader.ReloadResult> result,
            java.util.Optional<Throwable> failure
    ) {
        public ReloadOutcome {
            Objects.requireNonNull(programId, "programId");
            result = Objects.requireNonNull(result, "result");
            failure = Objects.requireNonNull(failure, "failure");
            if (result.isPresent() == failure.isPresent()) {
                throw new IllegalArgumentException("Outcome must contain exactly one of result or failure");
            }
        }

        public boolean failed() {
            return failure.isPresent() || result.filter(value -> !value.preprocessingSuccessful()).isPresent();
        }

        private static ReloadOutcome completed(
                ShaderResourceId id, ShaderPipelineReloader.ReloadResult result
        ) {
            return new ReloadOutcome(id, java.util.Optional.of(Objects.requireNonNull(result)), java.util.Optional.empty());
        }

        private static ReloadOutcome failed(ShaderResourceId id, Throwable failure) {
            return new ReloadOutcome(id, java.util.Optional.empty(), java.util.Optional.of(failure));
        }
    }
}
