# Rendering Backend and Resource Lifecycle Contract

> Status: common lifecycle contracts, frame-scoped borrowed main-color target callbacks, and a first off-screen RenderPearl clear-pass backend on both loaders are implemented. In-game smoke testing and general-purpose rendering remain pending.
> Last reviewed: 2026-12-13

## 1. Scope

This document specifies the responsibilities expected of the future rendering backend and the lifecycle rules that every adapter must honor.

The first implementation target is not an abstract universal GPU API. It is the rendering environment exposed by the supported Minecraft 26.4 client and the two loader integrations. Abstraction should follow verified platform capabilities rather than inventing unsupported portability.

## 2. Backend responsibilities

A backend implementation is expected to provide:

1. Initialization and shutdown.
2. Render-thread identification and task dispatch.
3. Capability discovery.
4. Import of Minecraft-owned render inputs.
5. Creation and destruction of Shandy-owned resources.
6. Execution of supported pass types.
7. Resource invalidation and recreation.
8. Runtime diagnostics and failure reporting.

The common API should describe these operations through interfaces and value types. The Fabric and NeoForge modules implement them using their actual supported hooks and rendering APIs.

## 3. Lifecycle state machine

Implemented in `common/.../runtime/BackendLifecycle.java`: a synchronized, pure-Java transition validator. `AbstractRenderBackend` now uses it to guard initialization and shutdown. The state model owns no Minecraft resources. Its allowed transitions are tested in `BackendLifecycleTest` and `AbstractRenderBackendTest`.

Proposed backend states:

- `UNINITIALIZED`: no backend resources exist.
- `INITIALIZING`: platform integration and required resources are being prepared.
- `READY`: backend may accept graph executions.
- `INVALIDATING`: current resources are being marked unusable due to reload, resize, or context change.
- `RECREATING`: dependent resources are being recreated.
- `SHUTTING_DOWN`: registrations and owned resources are being released.
- `FAILED`: initialization or recovery failed; execution is disabled until an explicit recovery path.

Expected transitions:

```text
UNINITIALIZED -> INITIALIZING -> READY
READY -> INVALIDATING -> RECREATING -> READY
READY -> SHUTTING_DOWN -> UNINITIALIZED
INITIALIZING -> FAILED
RECREATING -> FAILED
FAILED -> SHUTTING_DOWN -> UNINITIALIZED
```

Shutdown failure transitions back to `FAILED`; a later `close()` call may retry cleanup. Successful cleanup returns to `UNINITIALIZED`. The implementation must preserve the core guarantees:
- no graph executes before the backend is ready;
- invalidated handles cannot be used;
- shutdown is idempotent;
- partial initialization is cleaned up;
- failure is visible to the caller and diagnostics.

## 4. Render-thread contract

Implemented contract: `RenderThreadExecutor` exposes `isRenderThread()`, `submit(Runnable)`, and `assertRenderThread()`. `DelegatingRenderThreadExecutor` implements future completion/error propagation around a supplied thread check and dispatcher. Fabric and NeoForge now each have a thin adapter delegating to `Minecraft.isSameThread()` and `Minecraft.execute(Runnable)`.

Minecraft pipeline compilation setup is also dispatched through the supplied render executor: Shandy constructs the `PipelineBuilder` there, starts the asynchronous compile operation on the compilation executor, and finalizes `CompiledRenderPipeline.Pending` back on the render executor. The common `PipelineCompilationCoordinator.startOn(...)` helper makes setup dispatch explicit and propagates executor rejection and synchronous setup failures. This is a conservative thread-affinity boundary; it does not imply that shader compilation itself blocks the render thread.\n\nThe backend must define which operations require the render thread. At minimum, GPU resource creation, GPU resource destruction, binding, and command submission are expected to be render-thread-bound unless the exact Minecraft API documents otherwise.

The common `RenderThreadExecutor` interface defines render-thread detection, asynchronous task submission via `CompletableFuture<Void>`, and a fail-fast `assertRenderThread()` helper. `DelegatingRenderThreadExecutor` completes the future after the dispatched task finishes and propagates both dispatch and task failures. Minecraft's client event loop determines whether a task submitted from the current thread runs inline or is queued. The current adapters do not yet gate submissions on backend lifecycle state or cancel pending work during shutdown.

Do not block the render thread waiting for work that itself must execute on that thread. Avoid synchronous cross-thread waits that can deadlock.

Common code should not assume the render thread is the Java main thread. Those concepts may coincide in some contexts but must not be conflated in the contract.

## 5. Resource ownership

Every resource handle must communicate or imply a clear owner.

### Imported resources

Created and owned by Minecraft or another integration. Shandy may borrow them under a documented validity window. Shandy must not destroy them unless ownership is explicitly transferred.

Examples may include the main color target or depth data exposed by a verified render stage.

### Transient resources

Owned by Shandy and intended for a limited graph execution/frame. They may be reused only after lifetime analysis proves that previous contents are no longer needed and the resource descriptor is compatible.

### Persistent resources

Owned by a pipeline or subsystem across multiple frames. They require explicit disposal and invalidation behavior.

### History resources

Retain prior-frame data for temporal effects. They need defined reset behavior when camera, world, dimensions, render scale, or other relevant inputs change.

### Exported resources

Intentionally made available to external consumers. They cannot be returned to an allocator until the external ownership/lease contract ends.

Implemented common model: `ResourceHandle` is an opaque identifier plus `ResourceOwner`, `ResourceLifetime`, and `ResourceEpochToken`. It deliberately exposes no GPU object. `ResourceOwner` distinguishes Minecraft, Shandy, and external destruction responsibility; `ResourceLifetime` distinguishes imported, transient, persistent, history, and exported use. Each handle also carries an issuing-registry UUID, preventing accidental cross-registry reuse. `ResourceRegistry<T>` stores backend-specific values behind these handles. `acquire()` returns a scoped `ResourceLease<T>`; acquisition and lease-count changes are synchronized with invalidation. `unregister()` rejects new acquisitions immediately, while existing leases keep the allocation alive. Invalidation/close retires all current handles and defers Shandy-owned destruction until outstanding leases close. Borrowed Minecraft/external values are never destroyed by the registry. Destroyers execute outside the registry monitor through a configurable dispatcher. A backend-owned registry routes destruction through its `RenderThreadExecutor`: destruction runs inline when already on the render thread and is submitted otherwise. Off-thread submission is asynchronous; later task failures are the executor's responsibility. `AbstractRenderBackend` exposes registration/acquisition/unregistration/invalidation operations without exposing the registry itself, and invalidates all current handles during shutdown even if platform shutdown fails. Outstanding leases defer owned-resource destruction until released. The registry does not yet perform GPU allocation, descriptor compatibility checks, or ownership transfer.

The common `ShaderPipelineRuntime<T>` now owns an initially empty `PipelineCache<T>`, its `PipelineReloadCoordinator<T>`, and its `ShaderPipelineReloader<T>`. It exposes `reload`, `tryAcquire`, `acquire`, `generation`, and pending-request invalidation without exposing the coordinator. This allows loader code to construct the runtime before the first successful shader compile; render callbacks can skip an effect while `tryAcquire()` is empty. The runtime borrows (does not close) the loader's `ShaderSourceRepository`. Shutdown first closes the reloader/coordinator to invalidate pending requests, then closes the cache. Outstanding pipeline leases still defer native destruction through the configured disposal dispatcher. The runtime itself does not yet choose a program identifier, construct the loader compiler adapter, or schedule an effect.

Raw GPU objects should not escape the backend unless the low-level API explicitly documents the risks and lifetime.

## 6. Invalidation matrix

The following is the initial expected matrix. Each resource type may refine it, and implementation tests must verify it.

| Event | Imported handles | Transient resources | Persistent resources | History resources |
| --- | --- | --- | --- | --- |
| Resource reload | Reacquire if source identity/validity changes | Discard active allocations as needed | Rebuild if dependent on reloaded assets | Reset if shader/assets/inputs changed |
| Window resize | Reacquire current target and dimensions | Recreate dimension-dependent allocations | Recreate if dimensions are part of descriptor | Reset temporal history |
| Render scale change | Re-evaluate dimensions | Recreate dimension-dependent allocations | Recreate if dimension-dependent | Reset history |
| World/session change | Reacquire world-owned inputs | End current execution scope | Dispose world-scoped resources | Reset world-dependent history |
| Backend recreation | Re-import all external resources | Destroy all backend allocations | Recreate from descriptors | Reset all history |
| Pipeline disposal | Stop borrowing for this pipeline | Release after execution ends | Dispose owned resources | Dispose history resources |

A handle should carry a generation/epoch or equivalent validity mechanism so stale references can be rejected after recreation.

Implemented primitive: `ResourceEpoch` issues immutable `ResourceEpochToken` snapshots. Calling `invalidate()` advances the generation, making every previously issued token stale. `requireCurrent()` rejects stale or null tokens. This primitive does not own GPU resources and does not make a check-and-use sequence atomic; concrete handle owners must still define safe access/lease semantics.

## 7. Resize and dimension policy

Dimensions must not be assumed to equal the window's logical GUI dimensions.

The model should distinguish:
- physical framebuffer dimensions;
- GUI-scaled dimensions;
- render target dimensions;
- per-pass resolution scale;
- viewport/scissor dimensions.

A resource descriptor should resolve its dimensions against a specific frame/context. If dimensions change, dimension-dependent allocations must be recreated safely.

Zero-sized or temporarily unavailable targets must be handled explicitly; do not allocate invalid textures or divide by zero.

## 8. Resource reload

Reload handling must coordinate shader/program recreation and other assets that may be reloaded by Minecraft.

A safe sequence is conceptually:
1. stop scheduling affected pipelines;
2. mark dependent resources invalid;
3. dispose owned resources on the correct thread;
4. rebuild shader/program state and descriptors;
5. recreate persistent resources lazily or eagerly according to policy;
6. resume only after required dependencies are ready.

The actual sequence must be mapped to verified Minecraft 26.4 lifecycle callbacks. The current main-color target callbacks are read-only observations; the one-time probe uses a separate Shandy-owned off-screen texture and does not yet recreate persistent allocations on resize or reload.

## 9. Error handling

Backend failures should carry:
- backend identity and state;
- pipeline and pass identifier;
- operation being attempted;
- resource identifier and descriptor, if relevant;
- original exception/cause;
- whether the pipeline was disabled or partially executed.

The framework must define recovery behavior. It must not silently continue using invalid resources or return a stale prior-frame result unless the fallback is explicitly declared.

## 10. Capabilities

Implemented model: `BackendCapabilities` is an immutable snapshot of explicitly declared `RenderCapability` values. `RenderCapability` currently contains only coarse initial features. Loader adapters must report a capability only after verifying the exact runtime configuration and stage. The current enum is not a complete GPU feature taxonomy.

Capabilities should be discovered from the actual backend and runtime configuration, not inferred from the loader name alone.

Potential capability dimensions include:
- supported texture formats and usages;
- depth/stencil availability at a stage;
- multisample support and resolve behavior;
- shader language/profile features exposed by Minecraft;
- compute or storage access, if genuinely available;
- maximum texture dimensions;
- supported sampling/filtering modes;
- external target import support.

A graph should declare requirements and be rejected with diagnostics if they are unavailable. Do not design the first milestone around capabilities that the target Minecraft renderer does not expose.

## 11. Teardown and partial failure

Shutdown must:
- prevent new graph submissions;
- drain or reject pending tasks according to a documented policy;
- release Shandy-owned resources on the correct thread;
- unregister platform callbacks;
- invalidate all outstanding handles;
- be safe to call more than once.

If initialization fails halfway through, all successfully created resources and registrations must be released. Tests should inject failures at multiple initialization points.

## 12. Current implementation boundary

Implemented in `common/.../runtime/`:
- `BackendState` lifecycle vocabulary and `BackendLifecycle` transition validation;
- `RenderCapability` and immutable `BackendCapabilities`;
- `RenderThreadExecutor` and `DelegatingRenderThreadExecutor` with task/failure propagation;
- Fabric and NeoForge client event-loop adapters, with GPU adapters additionally asserting `RenderSystem.assertOnRenderThread()`;
- `RenderTargetSnapshot<T>` as frame-scoped metadata for a borrowed GPU texture view;
- `RenderBackend` and `AbstractRenderBackend` with render-thread lifecycle/resource guards and retryable cleanup;
- `ResourceEpoch` / `ResourceEpochToken`, opaque `ResourceHandle`, `ResourceOwner`, and `ResourceLifetime`;
- generic `ResourceRegistry<T>` and `ResourceLease<T>` with individual unregister, epoch invalidation, deferred owned-resource destruction, and borrowed-resource non-destruction.

Implemented in the loader modules:
- Fabric `LevelRenderEvents.AFTER_RENDER_PASS` and NeoForge `RenderLevelStageEvent.AfterLevel` hooks;
- synchronous listener APIs that expose the borrowed main world color `GpuTextureView` only for the callback duration;
- concrete first GPU backend adapters that lazily initialize on the render thread and close during client shutdown;
- a one-time 1×1 RGBA8 Shandy-owned texture/view allocation per client session;
- a RenderPearl render pass that clears that off-screen target, submits the command encoder, and releases the resource through the common lease-aware registry;
- probe failure containment: failures are logged and disable further attempts for that client session rather than escaping into Minecraft's render callback.

This is an actual GPU command/pass implementation in source, but it is only an off-screen clear probe. It does not modify the visible framebuffer or implement a user-facing shader/effect. Both loader variants compile in CI; actual in-game execution still requires smoke testing.

Still not implemented or verified:
- in-game smoke test on both loaders and multiple graphics backends;
- a public Shandy-owned pass/shader API and visible output;
- persistent or resize-dependent GPU allocations and descriptor-aware pooling;
- automatic invalidation/recreation for resource reload, resize, world/session changes, and device recreation;
- renderer compatibility certification.

The main-color view remains callback-scoped and is not registered as a durable `ResourceRegistry` entry.
## 13. Required tests

- backend state transition tests;
- wrong-thread operation assertions;
- queued task behavior before readiness and during shutdown;
- resource generation invalidation;
- resize and reload recreation;
- world/session transition cleanup;
- partial initialization rollback;
- repeated shutdown;
- capability mismatch diagnostics;
- no use-after-dispose in pass execution.
