# Loader Shader Runtime Integration

> Status: per-program runtime construction, reload wiring, and teardown are implemented for Fabric and NeoForge. End-to-end drawing and in-game verification remain pending.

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
    RenderPassProfile.COLOR_ONLY
);
```

NeoForge integrations use `NeoForgeShaderRuntimeService.registerProgram(...)` with the same arguments.

Registration must occur on Minecraft's render thread. The resource pair is loaded from:

- `assets/<namespace>/shaders/shandy/<path>.vsh`
- `assets/<namespace>/shaders/shandy/<path>.fsh`

Includes are loaded from `assets/<namespace>/shaders/shandy/include/<path>.glsl`.

The profile selects the first subpass of the corresponding Minecraft 26.4 standard `RenderPassLayouts` layout. The caller is responsible for choosing a profile compatible with the actual intended attachments. This is not a runtime validation of an arbitrary live target. Registration immediately attempts compilation against the currently published source snapshot; later resource reloads trigger another reload automatically. If registration happens before the first resource snapshot is published, the initial attempt reports missing stages and the next resource reload retries.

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

This is only safe lifetime access to the compiled pipeline; it is not yet a complete public drawing API. In particular, the current fullscreen executor uses a dedicated RGBA8 layout that is not automatically equivalent to each standard profile's selected subpass. Do not pass a leased pipeline to that executor until a compatible compile profile/layout contract is established.

## 5. Shutdown

Fabric's client-stopping callback and NeoForge's `ClientStoppingEvent` call the service shutdown hook. On the render thread, the service unregisters its source callback, closes the manager (which closes each registration and runtime), and closes the registry. The runtime invalidates pending work before retiring cached pipelines; outstanding leases defer pipeline destruction until release.

The loader's separate probe backend is shut down by its existing lifecycle hook.

## 6. Current limits

This integration currently constructs and reloads compiled pipelines. It does **not** yet:

- expose a public lease/acquisition API for consumers to draw a compiled pipeline;
- allocate an intermediate render target or perform final composition;
- schedule an effect into a supported visible render stage;
- prove that the selected profile matches a live attachment set;
- demonstrate a visible effect in an actual client.

The fullscreen-triangle executor exists as a lower-level primitive, but the full effect path is not connected. Do not interpret successful compilation as proof of visible rendering.
