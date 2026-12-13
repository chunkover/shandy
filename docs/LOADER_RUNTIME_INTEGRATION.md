# Loader Shader Runtime Integration

> Status: per-program runtime construction, reload wiring, callback-scoped scene input, resizable RGBA8 fullscreen output, synchronous off-screen fullscreen submission, and explicit composition back to Minecraft's standard color target are implemented for Fabric and NeoForge. In-game verification remains pending.

## 1. Ownership boundary

Each loader owns one `FabricShaderRuntimeService` or `NeoForgeShaderRuntimeService`. The service:

- borrows the loader's `ShaderSourceRepository`;
- owns a `ShaderProgramRegistry`;
- owns a `ShaderProgramRuntimeManager<CompiledRenderPipeline>`;
- creates one `ShaderPipelineRuntime` for each explicitly registered program;
- routes publication and pipeline disposal through Minecraft's client render executor;
- routes asynchronous shader compilation through the common fork-join pool;
- reloads all registered programs after a new immutable source generation is published;
- closes registrations and runtimes during client shutdown.

The service does not own the repository, Minecraft's GPU device, or the borrowed main render target. The GPU device is resolved lazily by the compiler supplier on the render executor. Pipeline builder setup and pending-pipeline finalization remain render-thread-confined.

## 2. Explicit program registration

A loader integration registers a program with a stable `ShaderResourceId` and a `RenderPassProfile`:

```java
FabricShaderRuntimeService.registerProgram(
    new ShaderResourceId("examplemod", "post/outline"),
    RenderPassProfile.FULLSCREEN_COLOR
);
```

NeoForge integrations use `NeoForgeShaderRuntimeService.registerProgram(...)` with the same arguments.

Registration must occur on Minecraft's render thread. The resource pair is loaded from:

- `assets/<namespace>/shaders/shandy/<path>.vsh`
- `assets/<namespace>/shaders/shandy/<path>.fsh`

Includes are loaded from `assets/<namespace>/shaders/shandy/include/<path>.glsl`.

The profile selects the first subpass of its corresponding layout:

- `COLOR_ONLY`, `COLOR_DEPTH`, and `DEPTH_ONLY` select Minecraft's standard `RenderPassLayouts`. Consumers must use these only with a compatible active attachment set; Shandy does not infer or validate arbitrary live target formats.
- `FULLSCREEN_COLOR` selects the exact Shandy-owned `RenderPassLayout.simple(..., RGBA8_UNORM, 1)` layout used by the fullscreen-triangle executor. This is the correct compile profile for that executor and its single RGBA8 color output. It is an off-screen pass contract, not a declaration that the Minecraft main target is RGBA8.

Registration immediately attempts compilation against the currently published source snapshot; later resource reloads trigger another reload automatically. If registration happens before the first resource snapshot is published, the initial attempt reports missing stages and the next resource reload retries.

Pipeline identifiers are derived as `<namespace>:shandy/<path>`. Program IDs must therefore be unique within the loader service.

## 3. Reload sequence

After the loader resource listener has built and atomically published a new `ShaderSourceRepository` generation, it notifies the runtime service. The service asks the manager to reload all registered programs.

For each program:

1. the common reloader acquires a lease on the published source generation;
2. vertex and fragment sources are preprocessed against the same immutable snapshot;
3. the compiler schedules device lookup and `PipelineBuilder` setup on Minecraft's render executor;
4. asynchronous compilation runs on the configured compilation executor;
5. pending-pipeline finalization returns to the render executor;
6. the reload coordinator publishes only the newest valid result to the cache;
7. stale or failed candidates are disposed through the graphics-thread dispatcher.

A preprocessing or compilation failure does not replace the last successfully published pipeline. One program's failure does not stop the rest of the reload batch.

## 4. Pipeline lease access

The manager exposes `tryAcquire(id)`, and each loader service exposes `tryAcquirePipeline(id)`. The service method is render-thread-confined and returns an optional `PipelineCache.Lease<CompiledRenderPipeline>`. Empty means the program has not compiled successfully yet. The consumer must keep the lease alive until every command using the pipeline has been recorded and submitted, then close it. Unknown program IDs are rejected.

A consumer can acquire a pipeline lease from `tryAcquirePipeline(id)` inside the fullscreen listener and pass it to `renderFullscreenEffect(snapshot, lease, sampler)`. The pass submits before the callback returns, so the lease can be closed immediately afterward. The adapter owns the intermediate target; the caller owns the sampler. The callback snapshot cannot be used outside its active callback.

## 5. Owned fullscreen intermediate target

Each loader now has a package-private `MinecraftFullscreenTarget`. It owns one `GpuTexture` and its `GpuTextureView` with both render-attachment and texture-binding usage, using the same `RGBA8_UNORM` format as `FULLSCREEN_COLOR`.

The public loader adapters expose `registerFullscreenTargetListener(...)`. During the documented post-level callback, the adapter creates the target on first use, resizes it transactionally when the main color view dimensions change, and supplies a common `FullscreenTargetSnapshot<GpuTextureView>` containing the borrowed scene input and distinct Shandy-owned output view. Before exposing the callback, it checks that the scene view and texture are open, that the texture has `USAGE_TEXTURE_BINDING`, and that its dimensions match the active RenderTarget. The listener is skipped if these conditions are not met.

The same adapter exposes `createFullscreenSampler()` and `renderFullscreenEffect(snapshot, pipelineLease, sampler)`. The latter verifies that the exact snapshot is currently being delivered to a listener, that the scene and output are distinct textures, and that the output is an RGBA8 render attachment. It records a fullscreen triangle pass, samples the scene view through `InSampler`, closes the RenderPass, and submits the command encoder synchronously. The caller owns and must close the sampler on the render thread; the pipeline lease may be closed after the method returns. Register this effect program with `RenderPassProfile.FULLSCREEN_COLOR`.

After the effect pass, call `compositeFullscreenEffect(snapshot, compositePipelineLease, sampler)` in the same callback to write the intermediate result back into Minecraft's main color target. The composite pipeline must be compiled with `RenderPassProfile.COLOR_ONLY` and sample `InSampler`; it should be a copy/composite shader, not the effect shader. The adapter validates that the intermediate can be sampled, the main color texture can be used as a render attachment, both views are open and distinct, and dimensions match the frame snapshot. The main target is overwritten by this pass. Submission is synchronous, so the composite pipeline lease may be released after return. The caller owns the sampler and must close it on the render thread.

- Construction allocates the requested positive dimensions.
- `resize` is a no-op when dimensions are unchanged.
- A resize allocates the replacement texture and view before retiring the previous pair, so allocation failure leaves the previous target intact.
- If view creation fails, the newly allocated texture is closed before the failure is propagated.
- `close` is idempotent; accessors reject use after close.
- The target owns both GPU objects. Callers borrow the view and must not close it.
- All methods that allocate, resize, access, or destroy GPU objects are render-thread-only.
- Both snapshot views are callback-scoped. Consumers must record and submit any work synchronously before returning; retaining either view or deferring GPU work is invalid.

The adapter closes the target during client shutdown. The effect pass consumes the borrowed main scene view and writes to the Shandy-owned intermediate; a separate caller-supplied COLOR_ONLY pipeline can now composite that intermediate back to the main target. The adapter does not silently copy or compose the image unless the listener explicitly calls both methods.

## 6. Shutdown

Fabric's client-stopping callback and NeoForge's `ClientStoppingEvent` call the service shutdown hook. On the render thread, the service unregisters its source callback, closes the manager (which closes each registration and runtime), and closes the registry. The runtime invalidates pending work before retiring cached pipelines; outstanding leases defer pipeline destruction until release.

The loader's separate probe backend is shut down by its existing lifecycle hook.

## 7. Current limits

This integration currently constructs and reloads compiled pipelines and has an explicit compatible layout for Shandy's fullscreen pass. It does **not** yet:

- expose a public drawing API for consumers;
- capture later overlays, see-through features, or all translucent/OIT stages in one universally equivalent hook;
- schedule an effect into a supported visible render stage;
- prove coexistence with alternate renderers;
- demonstrate a visible effect in an actual client.

Do not interpret successful compilation or the off-screen probe as proof of visible rendering.
