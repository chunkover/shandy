package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.Shandy;
import dev.chunkover.shandy.api.EffectDefinition;
import dev.chunkover.shandy.api.EffectParameterBlock;
import dev.chunkover.shandy.api.FullscreenEffectChainPlan;
import dev.chunkover.shandy.api.PostProcessing;
import dev.chunkover.shandy.api.RenderEffect;
import dev.chunkover.shandy.api.RenderPassProfile;
import dev.chunkover.shandy.api.ShaderResourceId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Loader-neutral orchestration for an ordered fullscreen chain.
 *
 * <p>Each immutable generation owns its resolved plan, program-registration
 * leases, and reusable sampler. A frame retains exactly one generation for its entire execution.
 * Replacements are prepared before publication, and retired generations keep
 * their registrations until their final in-flight frame releases them.</p>
 */
public final class FullscreenEffectChainController<S, P, A extends AutoCloseable>
        implements AutoCloseable, PostProcessing.ParameterUpdatable, PostProcessing.EffectChainUpdatable,
                PostProcessing.EffectChainParameterUpdatable {
    private final Backend<S, P, A> backend;
    private final AutoCloseable listenerRegistration;
    private final AtomicReference<Generation> current = new AtomicReference<>();
    private final FullscreenChainStatistics statistics = new FullscreenChainStatistics();
    private volatile boolean closed;

    private FullscreenEffectChainController(Backend<S, P, A> backend, FullscreenEffectChainPlan plan) {
        this.backend = Objects.requireNonNull(backend, "backend");
        Generation initial = createGeneration(Objects.requireNonNull(plan, "plan"));
        current.set(initial);
        AutoCloseable listener = null;
        try {
            listener = Objects.requireNonNull(
                    backend.registerFrameListener(this::renderFrame),
                    "backend returned a null frame-listener registration");
            listenerRegistration = listener;
        } catch (RuntimeException | Error failure) {
            current.set(null);
            closeAfterFailure(listener, failure);
            try {
                // A listener may have started a frame before registration failed.
                // Release the owner's reference rather than force-closing resources
                // that an already-retained frame may still be using.
                initial.release();
            } catch (RuntimeException | Error cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    public static <S, P, A extends AutoCloseable> FullscreenEffectChainController<S, P, A> install(
            Backend<S, P, A> backend, FullscreenEffectChainPlan plan) {
        return new FullscreenEffectChainController<>(backend, plan);
    }

    /** Returns an immutable snapshot of CPU-side chain execution counters and timings. */
    public FullscreenChainStatistics.Snapshot statisticsSnapshot() {
        return statistics.snapshot();
    }

    /** Returns the currently published immutable execution plan. */
    public FullscreenEffectChainPlan plan() {
        Generation generation = current.get();
        if (generation == null) throw new IllegalStateException("Fullscreen effect chain is closed");
        return generation.plan;
    }

    /**
     * Transactionally replaces the complete ordered chain. The source, screen
     * target, and composite program are fixed for the lifetime of this session.
     * The new generation is fully registered before it becomes visible.
     */
    @Override
    public synchronized void updateEffects(FullscreenEffectChainPlan replacement) {
        Objects.requireNonNull(replacement, "replacement");
        if (closed) throw new IllegalStateException("Fullscreen effect chain is closed");

        FullscreenEffectChainPlan installed = current.get().plan;
        if (replacement.source() != installed.source()
                || replacement.target() != installed.target()
                || !replacement.compositeProgram().equals(installed.compositeProgram())) {
            throw new IllegalArgumentException(
                    "A live chain replacement must preserve source, target, and composite program");
        }

        Generation candidate = createGeneration(replacement);
        Generation previous = current.getAndSet(candidate);
        // Frames that retained previous keep its leases alive. The owner
        // reference is released only after the replacement is published.
        previous.release();
    }

    /** Validates and atomically publishes parameters from a logically expanded replacement plan. */
    @Override
    public synchronized void updateEffectParameters(FullscreenEffectChainPlan replacement) {
        Objects.requireNonNull(replacement, "replacement");
        if (closed) throw new IllegalStateException("Fullscreen effect chain is closed");
        FullscreenEffectChainPlan installed = current.get().plan;
        if (replacement.source() != installed.source()
                || replacement.target() != installed.target()
                || !replacement.compositeProgram().equals(installed.compositeProgram())
                || replacement.passes().size() != installed.passes().size()) {
            throw new IllegalArgumentException("Parameter update must preserve the installed chain structure");
        }
        List<EffectParameterBlock> candidate = new ArrayList<>(replacement.passes().size());
        for (int index = 0; index < replacement.passes().size(); index++) {
            FullscreenEffectChainPlan.Pass previous = installed.passes().get(index);
            FullscreenEffectChainPlan.Pass next = replacement.passes().get(index);
            if (!previous.effect().effect().id().equals(next.effect().effect().id())
                    || !previous.effect().program().equals(next.effect().program())
                    || previous.input() != next.input() || previous.output() != next.output()) {
                throw new IllegalArgumentException("Parameter update must preserve pass IDs, programs, and dependencies");
            }
            candidate.add(next.effect().parameters());
        }
        current.get().parameters.set(List.copyOf(candidate));
    }

    /** Validates and atomically publishes parameter values for the current generation. */
    @Override
    public synchronized void updateParameters(List<RenderEffect> effects) {
        Objects.requireNonNull(effects, "effects");
        if (closed) throw new IllegalStateException("Fullscreen effect chain is closed");
        Generation generation = current.get();
        FullscreenEffectChainPlan plan = generation.plan;
        if (effects.size() != plan.passes().size()) {
            throw new IllegalArgumentException("Expected " + plan.passes().size()
                    + " effects but received " + effects.size());
        }

        List<EffectParameterBlock> candidate = new ArrayList<>(effects.size());
        for (int index = 0; index < effects.size(); index++) {
            RenderEffect effect = Objects.requireNonNull(effects.get(index), "effect");
            FullscreenEffectChainPlan.Pass installed = plan.passes().get(index);
            if (!installed.effect().effect().id().equals(effect.id())) {
                throw new IllegalArgumentException("Effect at index " + index + " must remain "
                        + installed.effect().effect().id() + "; received " + effect.id());
            }
            EffectDefinition definition = Shandy.findEffect(effect.id()).orElseThrow(() ->
                    new IllegalArgumentException("Effect is no longer registered: " + effect.id()));
            candidate.add(definition.pack(effect));
        }
        generation.parameters.set(List.copyOf(candidate));
    }

    private Generation createGeneration(FullscreenEffectChainPlan plan) {
        Map<ShaderResourceId, RegistrationSpec> unique = new LinkedHashMap<>();
        for (FullscreenEffectChainPlan.Pass pass : plan.passes()) {
            addRegistration(unique, pass.effect().program(), new RegistrationSpec(
                    RenderPassProfile.FULLSCREEN_COLOR, !pass.effect().parameters().isEmpty()));
        }
        addRegistration(unique, plan.compositeProgram(),
                new RegistrationSpec(RenderPassProfile.COLOR_ONLY, false));

        List<AutoCloseable> acquired = new ArrayList<>(unique.size());
        A sampler = null;
        try {
            for (Map.Entry<ShaderResourceId, RegistrationSpec> entry : unique.entrySet()) {
                RegistrationSpec spec = entry.getValue();
                acquired.add(Objects.requireNonNull(backend.acquireProgram(
                        entry.getKey(), spec.profile(), spec.parameterized()),
                        "program registration for " + entry.getKey()));
            }
            sampler = Objects.requireNonNull(backend.createSampler(), "backend sampler");
            return new Generation(plan, acquired, sampler);
        } catch (RuntimeException | Error failure) {
            closeAfterFailure(sampler, failure);
            for (int index = acquired.size() - 1; index >= 0; index--) {
                closeAfterFailure(acquired.get(index), failure);
            }
            throw failure;
        }
    }

    private void renderFrame(S snapshot) {
        Generation generation = acquireCurrentGeneration();
        if (generation == null) return;

        long startedAt = System.nanoTime();
        statistics.frameStarted();
        int executedPasses = 0;
        boolean compositeExecuted = false;
        FullscreenChainStatistics.Outcome outcome = FullscreenChainStatistics.Outcome.COMPLETED;
        List<EffectParameterBlock> frameParameters = generation.parameters.get();
        List<Lease<P>> leases = new ArrayList<>(generation.plan.passes().size());
        Lease<P> composite = null;
        A sampler = generation.sampler;
        Throwable primary = null;
        long acquisitionNanos = 0L;
        long recordingNanos = 0L;
        long submissionNanos = 0L;
        long cleanupNanos = 0L;
        try {
            for (FullscreenEffectChainPlan.Pass pass : generation.plan.passes()) {
                long acquisitionStartedAt = System.nanoTime();
                Optional<? extends Lease<P>> acquired;
                try {
                    acquired = backend.tryAcquirePipeline(pass.effect().program());
                } finally {
                    acquisitionNanos += System.nanoTime() - acquisitionStartedAt;
                }
                if (acquired.isEmpty()) {
                    outcome = FullscreenChainStatistics.Outcome.PIPELINE_UNAVAILABLE;
                    return;
                }
                leases.add(acquired.orElseThrow());
            }

            long compositeAcquisitionStartedAt = System.nanoTime();
            Optional<? extends Lease<P>> compositeAcquired;
            try {
                compositeAcquired = backend.tryAcquirePipeline(generation.plan.compositeProgram());
            } finally {
                acquisitionNanos += System.nanoTime() - compositeAcquisitionStartedAt;
            }
            if (compositeAcquired.isEmpty()) {
                outcome = FullscreenChainStatistics.Outcome.PIPELINE_UNAVAILABLE;
                return;
            }
            composite = compositeAcquired.orElseThrow();

            long recordingStartedAt = System.nanoTime();
            try (FrameSubmission frame = Objects.requireNonNull(
                    backend.beginFrame(), "backend frame submission")) {
                try {
                    for (int index = 0; index < generation.plan.passes().size(); index++) {
                        FullscreenEffectChainPlan.Pass pass = generation.plan.passes().get(index);
                        backend.renderPass(snapshot, pass, leases.get(index), sampler, frameParameters.get(index));
                        executedPasses++;
                    }
                    backend.composite(snapshot, generation.plan.finalBuffer(), composite, sampler);
                    compositeExecuted = true;
                } finally {
                    recordingNanos += System.nanoTime() - recordingStartedAt;
                }
                long submissionStartedAt = System.nanoTime();
                try {
                    frame.submit();
                } finally {
                    submissionNanos += System.nanoTime() - submissionStartedAt;
                }
            }
        } catch (RuntimeException | Error failure) {
            outcome = FullscreenChainStatistics.Outcome.FAILED;
            primary = failure;
            throw failure;
        } catch (Exception failure) {
            outcome = FullscreenChainStatistics.Outcome.FAILED;
            primary = failure;
            throw new IllegalStateException("Fullscreen chain execution failed", failure);
        } finally {
            long cleanupStartedAt = System.nanoTime();
            Throwable cleanup = null;
            if (composite != null) cleanup = closeCollecting(composite, cleanup);
            for (int index = leases.size() - 1; index >= 0; index--) {
                cleanup = closeCollecting(leases.get(index), cleanup);
            }
            cleanup = releaseCollecting(generation, cleanup);
            if (cleanup != null) {
                if (primary != null) primary.addSuppressed(cleanup);
                else outcome = FullscreenChainStatistics.Outcome.FAILED;
            }
            cleanupNanos = System.nanoTime() - cleanupStartedAt;
            statistics.record(System.nanoTime() - startedAt, acquisitionNanos, recordingNanos,
                    submissionNanos, cleanupNanos, outcome, executedPasses, compositeExecuted);
            if (cleanup != null && primary == null) {
                throw asRuntime("Failed to release fullscreen chain frame resources", cleanup);
            }
        }
    }

    private Generation acquireCurrentGeneration() {
        while (!closed) {
            Generation generation = current.get();
            if (generation == null) return null;
            if (generation.tryRetain()) return generation;
        }
        return null;
    }

    /**
     * Removes the frame listener and retires the active generation. Retired
     * generations are disposed after their final in-flight frame completes.
     * Loader backends with GPU resources require render-thread invocation.
     */
    @Override
    public synchronized void close() {
        if (closed) return;
        try {
            listenerRegistration.close();
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException("Failed to unregister fullscreen frame listener", failure);
        }
        closed = true;
        Generation generation = current.getAndSet(null);
        if (generation != null) generation.release();
    }

    private static Throwable closeCollecting(AutoCloseable resource, Throwable accumulated) {
        try {
            resource.close();
        } catch (Exception | Error failure) {
            if (accumulated == null) return failure;
            if (accumulated != failure) accumulated.addSuppressed(failure);
        }
        return accumulated;
    }

    private Throwable releaseCollecting(Generation generation, Throwable accumulated) {
        try {
            generation.release();
        } catch (RuntimeException | Error failure) {
            if (accumulated == null) return failure;
            if (accumulated != failure) accumulated.addSuppressed(failure);
        }
        return accumulated;
    }

    private static RuntimeException asRuntime(String message, Throwable failure) {
        if (failure instanceof Error error) throw error;
        if (failure instanceof RuntimeException runtime) return runtime;
        return new IllegalStateException(message, failure);
    }

    private static void closeAfterFailure(AutoCloseable resource, Throwable original) {
        if (resource == null) return;
        try {
            resource.close();
        } catch (Exception | Error cleanupFailure) {
            original.addSuppressed(cleanupFailure);
        }
    }

    private static void addRegistration(
            Map<ShaderResourceId, RegistrationSpec> registrations,
            ShaderResourceId id,
            RegistrationSpec candidate
    ) {
        RegistrationSpec previous = registrations.putIfAbsent(id, candidate);
        if (previous != null && !previous.equals(candidate)) {
            throw new IllegalArgumentException("Conflicting registration metadata for shader program " + id);
        }
    }

    private record RegistrationSpec(RenderPassProfile profile, boolean parameterized) {}

    private final class Generation implements AutoCloseable {
        private final FullscreenEffectChainPlan plan;
        private final List<AutoCloseable> registrations;
        private final A sampler;
        private final AtomicReference<List<EffectParameterBlock>> parameters;
        private final AtomicInteger references = new AtomicInteger(1);

        private Generation(FullscreenEffectChainPlan plan, List<AutoCloseable> registrations, A sampler) {
            this.plan = plan;
            this.registrations = List.copyOf(registrations);
            this.sampler = Objects.requireNonNull(sampler, "sampler");
            this.parameters = new AtomicReference<>(
                    plan.passes().stream().map(pass -> pass.effect().parameters()).toList());
        }

        private boolean tryRetain() {
            int observed;
            do {
                observed = references.get();
                if (observed == 0) return false;
                if (observed == Integer.MAX_VALUE) {
                    throw new IllegalStateException("Fullscreen chain generation reference count overflow");
                }
            } while (!references.compareAndSet(observed, observed + 1));
            return true;
        }

        private void release() {
            int remaining = references.decrementAndGet();
            if (remaining < 0) throw new IllegalStateException("Fullscreen chain generation released too many times");
            if (remaining == 0) close();
        }

        @Override
        public void close() {
            Throwable failure = closeCollecting(sampler, null);
            for (int index = registrations.size() - 1; index >= 0; index--) {
                failure = closeCollecting(registrations.get(index), failure);
            }
            if (failure != null) throw asRuntime("Failed to release fullscreen chain generation resources", failure);
        }
    }

    /** A single ordered GPU command submission for one complete chain frame. */
    public interface FrameSubmission extends AutoCloseable {
        /** Submits all recorded passes in order, after every pass has succeeded. */
        void submit();
        @Override void close();
    }

    public interface Backend<S, P, A extends AutoCloseable> {
        void registerProgram(ShaderResourceId id, RenderPassProfile profile, boolean parameterized);
        default AutoCloseable acquireProgram(
                ShaderResourceId id, RenderPassProfile profile, boolean parameterized) {
            registerProgram(id, profile, parameterized);
            return () -> {};
        }
        Optional<? extends Lease<P>> tryAcquirePipeline(ShaderResourceId id);
        /** Begins one command encoder shared by all passes and the composite in this frame. */
        default FrameSubmission beginFrame() {
            return new FrameSubmission() {
                @Override public void submit() {}
                @Override public void close() {}
            };
        }
        /**
         * Creates a sampler owned by one immutable chain generation. The
         * controller reuses it across frames and closes it when that generation
         * is retired after its final in-flight frame completes.
         */
        A createSampler();
        void renderPass(S snapshot, FullscreenEffectChainPlan.Pass pass, Lease<P> pipeline,
                        A sampler, EffectParameterBlock parameters);
        void composite(S snapshot, FullscreenEffectChainPlan.Buffer finalBuffer, Lease<P> pipeline, A sampler);
        AutoCloseable registerFrameListener(Consumer<S> listener);
    }

    public interface Lease<P> extends AutoCloseable {
        P value();
        @Override void close();
    }
}
