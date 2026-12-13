# Pipeline Reload Coordinator

`PipelineReloadCoordinator<T>` bridges asynchronous compilation and the lease-aware `PipelineCache<T>`.

## Why it exists

Resource reloads can overlap. A slow compile from an earlier reload must never overwrite a pipeline produced by a later reload. Compilation completion order is not publication order.

## Request protocol

- Every submitted compilation receives a monotonically increasing request generation.
- A newer submission makes every earlier request obsolete.
- Explicit invalidation makes all pending requests obsolete without closing the coordinator.
- Compilation runs independently; completion is marshalled to the supplied publication executor.
- Only the latest successful, non-empty result is published.
- Empty results and failures leave the current pipeline untouched.
- A successfully compiled but obsolete candidate is disposed through the supplied graphics-thread disposal dispatcher.
- Closing the coordinator invalidates pending work and rejects future submissions.

The coordinator serializes the generation check and cache replacement. This prevents a newer request from arriving between the final freshness check and publication.

## Ownership and executor contracts

The coordinator does not own the cache. Close the coordinator before closing the cache. The cache must remain open while a current request may publish.

The publication executor must be the executor on which cache replacement is permitted (normally Minecraft's render/reload executor). The disposal dispatcher must run inline when already on the graphics thread and enqueue otherwise. Neither executor may block waiting for work that requires the calling thread.

The compilation future transfers ownership of a non-empty candidate to the coordinator. The candidate is either published into the cache or disposed as obsolete. Do not independently close a candidate after passing it to `submit`.

## Failure behavior

- A compilation exception is propagated through the returned future; the active pipeline is retained.
- An empty compilation result reports `false`; the active pipeline is retained.
- An obsolete or invalidated result reports `false` after disposal has been dispatched.
- A publication-executor rejection completes the result exceptionally and attempts to dispose the candidate.
- A synchronous cache replacement/disposal-dispatch failure is propagated. Since cache replacement publishes before retiring the previous generation, the candidate may already be cache-owned when an old-generation disposal failure occurs.
- Asynchronous disposal failures belong to the dispatcher and must be logged/reported there.
