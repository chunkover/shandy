# Shader Program Registration and Reload

## Purpose

`ShaderProgramRegistry` is the common, loader-neutral index of shader programs that should be rebuilt after a resource reload. It bridges the loader resource listener and one or more `ShaderPipelineRuntime` instances without making the registry own GPU resources.

The registry deliberately stores a reload operation rather than a concrete backend pipeline type. This keeps common code independent of RenderPearl and lets each loader bind its own compiler/runtime.

## Registering a program

A loader integration or mod-facing API registers a stable `ShaderResourceId` and a reload function:

```java
ShaderProgramRegistry.Registration registration = registry.register(
    new ShaderResourceId("example", "post/outline"),
    runtime::reload
);
```

The returned registration handle is idempotent. Closing it removes only the exact registration created by that call; it cannot accidentally remove a later registration using the same identifier.

Duplicate identifiers are rejected. A caller that replaces a runtime must close the old registration before registering the replacement.

The registry does not own the runtime. The component that creates a `ShaderPipelineRuntime` must close it on the appropriate graphics thread and close its registration as part of teardown.

## Resource reload flow

After a loader publishes a new immutable `ShaderSourceRepository.Snapshot`, its resource callback can request:

```java
registry.reloadAll().thenAccept(batch -> {
    // Report per-program results; do not assume every program compiled.
});
```

`reloadAll()` snapshots the current registrations and invokes each reload operation. It returns a `ReloadBatch` containing one `ReloadOutcome` per registered program, sorted by identifier for deterministic diagnostics.

Each outcome contains either:
- a `ShaderPipelineReloader.ReloadResult`, including preprocessing diagnostics and whether a new pipeline was published; or
- the exception raised by synchronous setup or asynchronous compilation.

A preprocessing failure is represented as a completed outcome with diagnostics and is counted by `failedCount()`. A compiler exception is represented in `failure()`. One program's failure does not prevent other programs from being reloaded.

The resource reload callback runs on Minecraft's reload thread. The runtime's compiler adapter is responsible for scheduling all thread-affine GPU setup and finalization onto the render executor. Do not perform GPU work directly in the resource callback.

## Concurrency and lifecycle

- Registration and removal are synchronized.
- `programIds()` returns an immutable, sorted snapshot.
- `reloadAll()` operates on a snapshot. Registrations added or removed after the snapshot affect the next batch, not the active batch.
- Reload callbacks are invoked outside the registry monitor, so callbacks may safely register or unregister programs.
- Closing the registry clears registrations and rejects subsequent operations. It does not close registered runtimes.
- A registration handle may be closed repeatedly.
- The registry does not serialize reloads across separate batches. `ShaderPipelineRuntime`'s newest-request-wins coordinator remains responsible for stale compilation rejection for each program.

## Current integration boundary

The common registry and the Fabric/NeoForge source-generation callbacks now exist. The loader entrypoints do not yet construct and own per-program `ShaderPipelineRuntime` instances, and the resource callbacks are not yet wired to `reloadAll()`. Therefore this document describes the supported common contract, not a claim that automatic in-game shader recompilation is already active.

## Runtime ownership helper

`ShaderProgramRuntimeManager<T>` is the loader/backend-side owner for per-program `ShaderPipelineRuntime<T>` instances. A loader constructs each runtime with its concrete compiler, render publication executor, and graphics-thread disposal dispatcher, then transfers ownership with `register(id, runtime)`. The manager registers `runtime::reload` with the shared `ShaderProgramRegistry`, exposes managed IDs and `reloadAll()`, and closes each registration and runtime during teardown. The manager itself does not choose a pipeline layout or invent a default program identifier; those remain explicit loader/API decisions. Its `close()` must run on the graphics thread required by the owned runtimes.


### Per-program retirement

`ShaderProgramRuntimeManager.unregister(id)` removes one runtime from the manager
and from the shared reload registry, then closes that runtime. It returns
`false` when the identifier is not managed and `true` when it retires one
runtime. Closing the manager after an individual unregister remains safe.

Runtime retirement delegates native pipeline lifetime to `ShaderPipelineRuntime`
and its `PipelineCache`: outstanding pipeline leases remain valid until their
owners release them, and retired native pipelines are disposed through the
configured graphics-thread dispatcher. The manager does not forcibly invalidate
a pipeline object that an already-recorded frame still leases.

This primitive is also used by fullscreen session registration leases. The
registration pool retires the runtime only after the final session releases
its ownership; outstanding per-frame pipeline leases remain governed by the
pipeline runtime/cache lifetime rules above.


## Shared registration ownership

`ShaderProgramRegistrationPool` provides reference-counted ownership for
sessions that need the same backend program. The first acquisition creates the
underlying registration; compatible later acquisitions share it. Releasing a
lease retires the registration after the final owner leaves. A program ID
cannot be shared with conflicting render-pass or parameterization metadata.

The pool is the active registration owner for fullscreen sessions on both
Fabric and NeoForge. The loader shader runtime service exposes `acquireProgram(id, profile,
parameterized)`, and the fullscreen backend adapters delegate to it. The
single-effect controller owns one lease for its effect program and one for
its composite program. The chain controller owns one lease per unique program
ID, including the composite program; repeated passes using the same program
do not create duplicate registrations.

`acquire` reserves an in-flight entry under the pool monitor, then
runs the registrar callback outside the monitor. Concurrent acquisitions of
the same compatible program join that entry's completion future, so only one
registrar call is made. A failed registration is removed and all waiting
acquisitions observe the same failure; a later acquisition may retry.

Final-release callbacks and pool-shutdown callbacks run outside the monitor.
Pool shutdown is a force-retirement boundary: completed registrations are
closed immediately, including registrations with outstanding lease handles.
If shutdown races with an in-flight registrar, its eventual registration is
closed as soon as it completes. Later lease closes are harmless.

Controllers acquire all required program leases before publishing their frame
listener. If acquisition or listener registration fails, already-acquired
leases are rolled back in reverse order. On normal teardown, the frame
listener is removed first and program leases are then released in reverse
order. If listener removal fails, teardown remains retryable and leases stay
alive while the listener may still execute.

The pool's registrar and final-release callbacks ultimately register or
unregister GPU-backed runtimes. Consequently, acquisition and final release
must occur on the Minecraft render thread in the current Fabric/NeoForge
adapters. Dynamic effect-chain replacement is implemented through immutable generation
publication and overlap-safe lease ownership; see the section below.

## Dynamic fullscreen chain generations

FullscreenEffectChainController supports transactional replacement through
PostProcessing.Session.updateEffects(List<RenderEffect>). A replacement is
resolved into a complete immutable plan and acquires a fresh set of unique
program-registration leases before the active generation is changed. A failed
validation or registration rolls back only the candidate generation and leaves
the old chain active.

Each generation owns its plan, packed parameter snapshot, and registration
leases. The controller's atomic current-generation reference is read by each
frame callback; a frame increments that generation's reference count before
using it and releases the reference after all frame-scoped pipeline and sampler
resources are closed. Publishing a replacement or closing the session releases
the generation's owner reference. Registration leases are closed only when the
owner and all in-flight frame references have left the generation.

This overlap-safe retirement is important even though the current loader hooks
are normally serialized on Minecraft's render thread: it makes the ownership
contract explicit and keeps the controller correct if callback execution and
session operations overlap. Replacement requires the render thread in the
current loader adapters because registration acquisition and final release
may create or retire GPU-backed runtimes. The shared registration pool handles
program deduplication across both old and new generations during the overlap.


## Fullscreen chain execution diagnostics

`FullscreenEffectChainController.statisticsSnapshot()` returns an immutable
snapshot with the number of frames started, completed, skipped because a
pipeline was not yet available, and failed. It also reports successfully
executed effect passes, successful composites, cumulative CPU-side callback
duration, and the maximum observed callback duration.

A frame is counted as completed only after its composite callback returns
successfully. A missing effect or composite pipeline counts as a skipped frame,
not a failure; any passes already completed before a later pipeline becomes
unavailable are reflected in `passesExecuted`. Exceptions during execution or
resource cleanup count as failures. Frames received after the controller has
closed are not counted because no generation is retained.

Duration measurements use `System.nanoTime()` around the CPU-side frame
callback and its resource cleanup. They do not measure GPU execution,
asynchronous command completion, presentation latency, or actual frame time.
Snapshots are approximate if read concurrently with frame recording. The
counters are intended for diagnostics and coarse profiling, not as a
synchronization primitive or a substitute for GPU timestamp queries.


## Fullscreen chain resource reuse

Each active chain generation now owns one linear clamp-to-edge sampler in
addition to its program-registration leases. The sampler is created when the
generation is prepared, reused by every frame that retains that generation,
and closed only when the generation's owner and all in-flight frame references
have been released. A replacement generation gets its own sampler before
publication; the previous sampler remains valid for any frame still executing
the previous generation. Failed generation setup closes the candidate sampler
and rolls back candidate registrations.

Fabric and NeoForge also retain a pair of RGBA8 intermediate targets for the
active chain and reuse them across frames at an unchanged render resolution.
Both targets are replaced transactionally when dimensions change and released
when the final chain listener is removed or client resources shut down. This
avoids per-frame intermediate texture/view allocation. The chain now also
shares one command encoder and one submission across all passes in a frame;
each pass still has its own render pass and fullscreen draw.

The sampler reuse reduces sampler creation from once per frame to once per
published chain generation. It is a resource-allocation optimization, not a
claim that GPU execution time or frame rate has improved; those require
measurement on the target renderer and hardware.


## Fullscreen chain command submission

A chain frame records every effect pass and its final composite into one
RenderPearl `CommandEncoder`. The encoder is submitted once, after all render
passes have been recorded successfully. This preserves the declared pass order
and avoids creating and submitting a separate encoder for every effect and the
composite.

The loader adapters scope the encoder to one render-thread frame callback.
Each pass still creates and closes its own RenderPearl `RenderPass`; only the
command encoder and submission are shared. Parameter uploads use that same
encoder's transient-memory allocator. If recording any pass or the composite
fails, the batch is closed without submitting the partially recorded chain.
Single-effect fullscreen sessions retain their existing standalone submission
path.

This reduces the chain's command-encoder creation and submit count from
`effect pass count + 1` to one per completed frame. It does not reduce the
number of render passes or fullscreen draws. These are CPU-side recording
optimizations, not claims of measured FPS or GPU-time improvement. GPU-side
pass dependencies and visual correctness still require runtime validation on
the target Minecraft renderer.


## CPU-side chain phase timings

The chain statistics snapshot separates CPU time spent acquiring per-frame
pipeline leases, recording the ordered render passes and composite, submitting
the command encoder, and releasing frame resources. These values are cumulative
nanoseconds across observed frames and are intended to identify CPU-side
bottlenecks. They are not GPU execution timings: `submit()` records the CPU
cost of submitting work, not the time until the GPU finishes it. The categories
are independently measured and should not be summed as a strict partition of
the total callback duration because instrumentation and scope boundaries differ.


### Per-frame phase maxima

The statistics snapshot also exposes the maximum observed CPU duration for each measured phase:
- `maxPipelineAcquisitionNanos`
- `maxCommandRecordingNanos`
- `maxCommandSubmissionNanos`
- `maxResourceCleanupNanos`

These maxima are useful alongside cumulative totals: a large total may simply reflect many frames, while a large maximum points to an individual callback with an unusually expensive phase. They are lifetime maxima for the session statistics object and are not reset when the effect chain is replaced. Like all other durations here, they measure CPU-side elapsed time only.


The snapshot also provides per-frame averages for each phase via
`averagePipelineAcquisitionNanos()`, `averageCommandRecordingNanos()`,
`averageCommandSubmissionNanos()`, and `averageResourceCleanupNanos()`.
Each average divides the corresponding cumulative phase duration by
`framesStarted`, matching the existing `averageExecutionNanos()` convention.
A zero-frame snapshot returns zero for every average.
