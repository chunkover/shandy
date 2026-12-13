# Compiled Pipeline Cache

`PipelineCache<T>` is the common ownership primitive for publishing compiled Minecraft pipelines without destroying a pipeline that is still in use.

## Publication protocol

1. Capture the current source/resource generation.
2. Compile and finalize a complete replacement pipeline.
3. If compilation fails or produces no pipeline, keep the currently published generation unchanged.
4. Once the replacement is fully usable, call `replace(replacement)` on the graphics thread.
5. New render work acquires a lease and sees the newly published generation.
6. Work that already holds a lease may finish against the old generation.
7. The old pipeline is disposed after its final lease is released.

The cache never publishes a partially compiled value. The caller owns the decision about whether a completed compilation is still current; resource-reload generation tokens should be checked before calling `replace`.

## Thread-affinity contract

The cache is thread-safe for publication and lease accounting, but it does not select or enforce a graphics executor. Use the two-argument constructor with a dispatcher that runs inline when already on the graphics thread and enqueues otherwise. The final lease may be released by a non-render thread; the dispatcher ensures native pipeline destruction still occurs on the correct thread.

The dispatcher must not block waiting for work that requires the calling thread. If it enqueues asynchronously, it is responsible for reporting failures that occur after enqueueing. The one-argument constructor uses direct disposal and is suitable only when all disposal-triggering operations already run on the correct thread.

## Failure behavior

- A failed compilation must not call `replace`; the previous generation remains active.
- Replacing with the same object instance is rejected.
- Closing the cache prevents new acquisitions and replacements.
- Existing leases remain usable after replacement or cache close.
- Every retired generation is scheduled for disposal exactly once, after its lease count reaches zero.
- If disposal dispatch throws synchronously, the replacement remains published (or the cache remains closed); the dispatch failure is propagated.
- If asynchronous disposal itself fails, the dispatcher owns error reporting.

## Scope

This is an ownership/publication primitive, not yet the complete loader integration. The Fabric and NeoForge adapters still need to connect Minecraft pipeline compilation, reload generations, and actual RenderPass execution to this cache. It also does not own Minecraft-provided render targets or attachment views.
