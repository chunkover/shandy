package dev.chunkover.shandy.runtime;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/**
 * Low-overhead, loader-neutral counters for fullscreen effect-chain execution.
 *
 * <p>Snapshots are approximate while frames are being recorded concurrently.
 * Durations measure CPU-side callback time only; they do not measure GPU
 * completion, shader execution time, or presentation latency.</p>
 */
public final class FullscreenChainStatistics {
    private final LongAdder framesStarted = new LongAdder();
    private final LongAdder framesCompleted = new LongAdder();
    private final LongAdder framesSkippedPipelineUnavailable = new LongAdder();
    private final LongAdder framesFailed = new LongAdder();
    private final LongAdder passesExecuted = new LongAdder();
    private final LongAdder compositesExecuted = new LongAdder();
    private final LongAdder totalExecutionNanos = new LongAdder();
    private final LongAdder pipelineAcquisitionNanos = new LongAdder();
    private final LongAdder commandRecordingNanos = new LongAdder();
    private final LongAdder commandSubmissionNanos = new LongAdder();
    private final LongAdder resourceCleanupNanos = new LongAdder();
    private final AtomicLong maxExecutionNanos = new AtomicLong();
    private final AtomicLong maxPipelineAcquisitionNanos = new AtomicLong();
    private final AtomicLong maxCommandRecordingNanos = new AtomicLong();
    private final AtomicLong maxCommandSubmissionNanos = new AtomicLong();
    private final AtomicLong maxResourceCleanupNanos = new AtomicLong();

    void frameStarted() {
        framesStarted.increment();
    }

    void record(long elapsedNanos, long acquisitionNanos, long recordingNanos,
            long submissionNanos, long cleanupNanos, Outcome outcome,
            int executedPasses, boolean compositeExecuted) {
        switch (outcome) {
            case COMPLETED -> framesCompleted.increment();
            case PIPELINE_UNAVAILABLE -> framesSkippedPipelineUnavailable.increment();
            case FAILED -> framesFailed.increment();
        }
        passesExecuted.add(executedPasses);
        if (compositeExecuted) compositesExecuted.increment();
        long elapsed = Math.max(0L, elapsedNanos);
        totalExecutionNanos.add(elapsed);
        pipelineAcquisitionNanos.add(Math.max(0L, acquisitionNanos));
        commandRecordingNanos.add(Math.max(0L, recordingNanos));
        commandSubmissionNanos.add(Math.max(0L, submissionNanos));
        long acquisition = Math.max(0L, acquisitionNanos);
        long recording = Math.max(0L, recordingNanos);
        long submission = Math.max(0L, submissionNanos);
        long cleanup = Math.max(0L, cleanupNanos);
        resourceCleanupNanos.add(cleanup);
        maxExecutionNanos.accumulateAndGet(elapsed, Math::max);
        maxPipelineAcquisitionNanos.accumulateAndGet(acquisition, Math::max);
        maxCommandRecordingNanos.accumulateAndGet(recording, Math::max);
        maxCommandSubmissionNanos.accumulateAndGet(submission, Math::max);
        maxResourceCleanupNanos.accumulateAndGet(cleanup, Math::max);
    }

    /** Returns an immutable, point-in-time snapshot of the accumulated counters. */
    public Snapshot snapshot() {
        return new Snapshot(
                framesStarted.sum(),
                framesCompleted.sum(),
                framesSkippedPipelineUnavailable.sum(),
                framesFailed.sum(),
                passesExecuted.sum(),
                compositesExecuted.sum(),
                totalExecutionNanos.sum(),
                maxExecutionNanos.get(),
                pipelineAcquisitionNanos.sum(),
                commandRecordingNanos.sum(),
                commandSubmissionNanos.sum(),
                resourceCleanupNanos.sum(),
                maxPipelineAcquisitionNanos.get(),
                maxCommandRecordingNanos.get(),
                maxCommandSubmissionNanos.get(),
                maxResourceCleanupNanos.get());
    }

    enum Outcome {
        COMPLETED,
        PIPELINE_UNAVAILABLE,
        FAILED
    }

    /** All durations are CPU-side callback durations, not GPU timings. */
    public record Snapshot(
            long framesStarted,
            long framesCompleted,
            long framesSkippedPipelineUnavailable,
            long framesFailed,
            long passesExecuted,
            long compositesExecuted,
            long totalExecutionNanos,
            long maxExecutionNanos,
            long pipelineAcquisitionNanos,
            long commandRecordingNanos,
            long commandSubmissionNanos,
            long resourceCleanupNanos,
            long maxPipelineAcquisitionNanos,
            long maxCommandRecordingNanos,
            long maxCommandSubmissionNanos,
            long maxResourceCleanupNanos) {
        /** Preserves the phase-total snapshot constructor for existing integrations. */
        public Snapshot(long framesStarted, long framesCompleted,
                long framesSkippedPipelineUnavailable, long framesFailed,
                long passesExecuted, long compositesExecuted,
                long totalExecutionNanos, long maxExecutionNanos,
                long pipelineAcquisitionNanos, long commandRecordingNanos,
                long commandSubmissionNanos, long resourceCleanupNanos) {
            this(framesStarted, framesCompleted, framesSkippedPipelineUnavailable, framesFailed,
                    passesExecuted, compositesExecuted, totalExecutionNanos, maxExecutionNanos,
                    pipelineAcquisitionNanos, commandRecordingNanos, commandSubmissionNanos,
                    resourceCleanupNanos, 0L, 0L, 0L, 0L);
        }

        /** Preserves the original snapshot constructor for existing integrations. */
        public Snapshot(long framesStarted, long framesCompleted,
                long framesSkippedPipelineUnavailable, long framesFailed,
                long passesExecuted, long compositesExecuted,
                long totalExecutionNanos, long maxExecutionNanos) {
            this(framesStarted, framesCompleted, framesSkippedPipelineUnavailable, framesFailed,
                    passesExecuted, compositesExecuted, totalExecutionNanos, maxExecutionNanos,
                    0L, 0L, 0L, 0L);
        }

        public long averageExecutionNanos() {
            return average(totalExecutionNanos);
        }

        public long averagePipelineAcquisitionNanos() {
            return average(pipelineAcquisitionNanos);
        }

        public long averageCommandRecordingNanos() {
            return average(commandRecordingNanos);
        }

        public long averageCommandSubmissionNanos() {
            return average(commandSubmissionNanos);
        }

        public long averageResourceCleanupNanos() {
            return average(resourceCleanupNanos);
        }

        private long average(long totalNanos) {
            return framesStarted == 0 ? 0L : totalNanos / framesStarted;
        }
    }
}
