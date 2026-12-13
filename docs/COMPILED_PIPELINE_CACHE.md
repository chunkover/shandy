# Compiled Pipeline Cache

`PipelineCache<T>` is the common ownership primitive for publishing compiled Minecraft pipelines without destroying a pipeline that is still in use.

## Publication protocol

1. Capture the current source/resource generation.
2. Compile and finalize a complete replacement pipeline.
3. If compilation fails or produces no pipeline, keep the currently published generation unchanged.
4. Once the replacement is fully usable, call `replace(replacement)` on the graphics thread.
5. New render work acquires a lease and sees the newly published generation.
6. Work that already holds a lease may finish against the old generation.
7. The old pipeline is closed after its final lease is released.

The cache never publishes a partially compiled value. The caller owns the decision about whether a completed compilation is still current; resource-reload generation tokens should be checked before calling `replace`.

## Thread-affinity contract

The cache is thread-safe for publication and lease accounting, but it does not select or enforce a graphics executor. Call `replace` and `close` on the graphics thread. A lease that releases the final reference to a retired generation invokes that pipeline’s `close` method on the thread closing the lease. Therefore, render code must close leases on the graphics thread. Do not close a render-pipeline lease from an arbitrary worker executor.

If asynchronous disposal is needed later, add an explicit render-thread disposal dispatcher rather than silently moving GPU destruction onto an arbitrary thread.

## Failure behavior

- A failed compilation must not call `replace`; the previous generation remains active.
- Replacing with the same object instance is rejected.
- Closing the cache prevents new acquisitions and replacements.
- Existing leases remain usable after replacement or cache close.
- Every retired generation is closed exactly once, after its lease count reaches zero.
- If closing an unleased retired pipeline throws during `replace`, the replacement remains published; the disposal failure is propagated to the caller.
- If closing the final leased pipeline throws, the lease is already closed and the disposal failure is propagated from `Lease.close`.

## Scope

This is an ownership/publication primitive, not yet the complete loader integration. The Fabric and NeoForge adapters still need to connect Minecraft pipeline compilation, reload generations, and actual RenderPass execution to this cache. It also does not own Minecraft-provided render targets or attachment views.
