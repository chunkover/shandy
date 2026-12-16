package dev.chunkover.shandy.runtime;

import dev.chunkover.shandy.api.ComputeDispatch;
import dev.chunkover.shandy.api.ComputeLimits;
import dev.chunkover.shandy.api.ComputePipelineDescriptor;

import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Optional native compute implementation supplied by a graphics backend.
 *
 * <p>Implementations must report limits queried from the active device.
 * Compilation and dispatch are backend-specific. A batch's completion stage
 * must complete only after submitted GPU work has finished using its pipeline
 * and bound resources; this lets Shandy retain resource leases safely.</p>
 */
public interface ComputeExecutionBackend<T extends AutoCloseable> {
    ComputeLimits limits();

    CompletableFuture<Optional<T>> compile(
            ComputePipelineDescriptor descriptor,
            ShaderProgramPreprocessor.StageSource source
    );

    /** Begins one command batch. Closing an unsubmitted batch discards it. */
    Batch<T> beginBatch();

    interface Batch<T> extends AutoCloseable {
        /** Records a dispatch; it must not submit the batch. */
        void dispatch(T pipeline, ComputeDispatch dispatch,
                      ShaderBindingResolver.ResolvedBindings bindings);

        /** Records the requested visibility barrier in this same batch. */
        void memoryBarrier(Set<Barrier> barriers);

        /**
         * Submits the batch and completes only when GPU execution has finished.
         * The returned stage must not merely signal CPU-side queue submission.
         */
        CompletionStage<Void> submit();

        /** Closes the recording object; an unsubmitted batch is discarded. */
        @Override
        void close();
    }

    enum Barrier {
        STORAGE_BUFFER,
        STORAGE_TEXTURE,
        TEXTURE_FETCH,
        BUFFER_TRANSFER
    }
}
