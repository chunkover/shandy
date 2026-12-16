# Public API Design Principles

> Status: proposed design guidance. Existing classes are identified separately from future API sketches.
> Last reviewed: 2026-12-13

## 1. Goals

The public API should let downstream mod developers describe rendering intent without forcing them to own loader-specific hooks, GPU resource lifetimes, or implementation details.

The API should also avoid hiding important constraints. A convenient call must not imply that an unsupported render domain, target, or effect is magically available.

## 2. Existing API (implemented descriptor layer)

The current common module contains:

- `RenderSource`: initial source-domain enum.
- `RenderTarget`: initial output-target enum.
- `RenderEffect`: immutable effect identifier and parameter map.
- `Effects`: static factories for grayscale, blur, bloom, and vignette descriptors.
- `RenderPipeline`: immutable source/effect/target description.
- `RenderPipelines`: builder for the current descriptor model.

These classes describe intent only. They do not compile a graph, allocate a framebuffer, bind a shader, or execute an effect by themselves. The common API also defines `ShaderResourceId` (validated `namespace:path` identity) and `ShaderStage` (`VERTEX`, `FRAGMENT`, `COMPUTE`), while the runtime defines the loader-neutral `ShaderSource` lookup contract. Fabric and NeoForge resource-pack ingestion, GLSL include preprocessing, complete vertex/fragment program preparation, asynchronous Minecraft render-pipeline compilation/publication, and low-level fullscreen triangle execution are implemented. The loader adapters also provide a Shandy-owned RGBA8 intermediate target and an explicit composite operation back to Minecraft's main color target. These are low-level callback-scoped APIs; they do not yet automatically translate `RenderPipeline` or `EffectPlan` into registered programs and executed passes. The runtime also includes `RenderTargetSnapshot<T>`, a frame-scoped metadata wrapper for a borrowed platform color view.

### Shader source snapshots and reload publication

`ShaderSourceMap` is an immutable in-memory collection of stage sources and GLSL includes. `ShaderSourceRepository` atomically publishes a fully prepared map as a monotonically increasing generation. A compilation must acquire one `ShaderSourceRepository.SnapshotLease` and resolve all of its stages/includes through that leased snapshot; it must not repeatedly query the repository during one compile. Publishing a later generation retires the old generation for new acquisitions, while existing leases keep it alive. A generation-specific disposer runs exactly once after retirement and the final lease closes. Use `snapshot()` only for immutable Java-string data that does not depend on generation-owned native resources. Resource I/O and reload listener registration are implemented in both loader adapters; native include-object bridging and GPU pipeline creation remain pending.

### Built-in effect shader bindings (implemented)

`BuiltinEffectCatalog.shaderProgram(effect)` resolves a built-in effect
descriptor to a bundled shader resource when a matching program exists.
Currently, `shandy:grayscale`, `shandy:invert`, `shandy:sepia`, and `shandy:vignette` resolve to their corresponding `shandy:examples/post/*` programs. Blur and bloom remain unsupported. A parameter shape that does not match the registered descriptor also returns an empty result.

This catalog is resource metadata only. It does not register the program with
Fabric or NeoForge, compile it, allocate targets, or execute it. Consumers
still need the loader runtime and callback-scoped fullscreen APIs described
below. This deliberately avoids presenting an unresolved descriptor as a
working visual effect.

## 3. Loader-specific frame input callbacks

The Fabric module exposes `FabricRenderTargetEvents.registerMainColorTargetListener(...)`, invoked from Fabric API 0.169.3+26.4 `LevelRenderEvents.AFTER_RENDER_PASS`. The NeoForge module exposes `NeoForgeRenderTargetEvents.registerMainColorTargetListener(...)`, invoked from `RenderLevelStageEvent.AfterLevel` on NeoForge 26.4.x. Both provide a `RenderTargetSnapshot<GpuTextureView>` for the main color view and an optional validated depth view. The depth view is exposed only when it is open, has the supported `D32_FLOAT` format, supports render-attachment usage, and matches the active target dimensions. Both views are borrowed and callback-scoped; graph consumers can resolve the depth view as a history attachment input without requiring sampled-texture usage.

Both adapters also expose `registerFullscreenTargetListener(...)`. Its callback receives a `FullscreenTargetSnapshot<GpuTextureView>` containing the scene color view and a distinct Shandy-owned RGBA8 output view. The adapter allocates this output lazily, resizes it to the observed scene-view dimensions, and closes it during client shutdown. Before dispatch, it verifies that the scene texture is open, has `USAGE_TEXTURE_BINDING`, and matches the render target dimensions.

The adapters expose `createFullscreenSampler()` and `renderFullscreenEffect(snapshot, pipelineLease, sampler)`. The latter is permitted only for the exact snapshot currently being delivered to a fullscreen listener. It verifies distinct source/output textures and a compatible RGBA8 render-attachment output, then records and submits the fullscreen triangle pass synchronously. Consumers must register the program with `RenderPassProfile.FULLSCREEN_COLOR`, provide the expected `InSampler` binding, and close their sampler on the render thread. The pipeline lease can be closed after the method returns.

These are intentionally borrowed, synchronous callback APIs, not durable resource handles. Neither view may be retained, closed, or used by work deferred beyond the callback. Fabric's `AFTER_RENDER_PASS` occurs before some later overlays and, with improved transparency, before translucent OIT rendering; NeoForge's `AfterLevel` is emitted after the level renderer completes. They are therefore not semantically identical final-frame hooks. The fullscreen callback exposes both the effect and composite operations, but the adapters do not yet automatically construct or execute them from the common declarative API. The adapters remain separate because their hook contracts differ.

## 4. API layers

### High-level effect API

Should provide stable, typed parameters and useful defaults. Avoid exposing raw shader uniforms as the beginner API.

Each built-in effect needs documented:
- parameter names, types, units, valid ranges, defaults;
- color-space and alpha behavior;
- supported render domains and stages;
- required input data;
- quality/performance characteristics;
- fallback or unsupported behavior.

### Pipeline API

Should model pass dependencies and resource flow. An ordered builder may remain as convenient syntax, but the underlying representation should be able to express branches, shared inputs, and explicit resource versions.

### Low-level API

Should expose custom pass/shader integration for advanced users. It must define ownership, thread affinity, resource validity, and cleanup. Low-level work that cannot be analyzed must opt out of unsafe optimizer transformations.

### Lifecycle API

Should expose lifecycle-safe handles or registrations rather than leaking raw GPU object ownership into arbitrary mod code. The API should state when registrations become active and how they are disposed.

## 5. API design rules

1. Keep `common` free of Fabric and NeoForge types.
2. Avoid Minecraft classes in the common public API unless there is a compelling, documented reason.
3. Prefer immutable descriptors and explicit builders.
4. Validate parameters at construction time where possible.
5. Separate description, validation, compilation, and execution.
6. Never allocate GPU resources during descriptor or graph construction.
7. Make ownership and thread affinity explicit.
8. Represent unsupported capability as a clear result/diagnostic.
9. Avoid a public API that assumes all render domains share one hook.
10. Preserve source compatibility deliberately; document API stability level.
11. Do not expose implementation-specific framebuffer or shader objects as the only extension point.
12. Keep convenience methods layered on top of the same core graph model.

## 6. Illustrative API sketches (not implemented)

### High-level effects

```java
var effect = RenderEffects.create()
    .blur(8)
    .bloom(0.7)
    .colorGrading(ColorPreset.CINEMATIC)
    .vignette(0.4)
    .build();
```

### Pipeline construction

```java
var graph = RenderGraph.create()
    .input(SceneColor.MAIN)
    .pass(Effects.bloom())
    .pass(Effects.blur(4))
    .output(RenderTarget.SCREEN)
    .compile();
```

### Targeted entity effect

```java
entityEffects.attach(entityId, Effects.outline());
```

This is only a desired usage shape. Before implementing it, specify how the entity is isolated, which render stage provides the required data, how identity is tracked across frames, and what happens when the target is not rendered or unloaded.

## 7. Error and capability model

Prefer explicit validation and capability results over late failures deep inside rendering code. A diagnostic should identify:

- the unsupported operation;
- the requested render domain or stage;
- the missing capability or unavailable input;
- the affected pass;
- a practical resolution when one exists.

Do not silently substitute a visually different effect.

## 8. Examples are part of API design

Every public API feature should be exercised by a small consumer example mod. The example should compile against the published API rather than reaching into Shandy internals. This is the best way to detect whether the API is actually usable by another mod author.


## 9. Fabric shader resource loading (implemented)

The Fabric adapter registers a client-resource reload listener through Fabric API's
`ResourceLoader`. It reads the effective resources selected by Minecraft's active
resource packs and atomically publishes a new `ShaderSourceRepository` snapshot.
A failed read or invalid resource identifier aborts the reload publication; the
previous snapshot remains available.

Resource layout:

```text
assets/<namespace>/shaders/shandy/<program>.vsh
assets/<namespace>/shaders/shandy/<program>.fsh
assets/<namespace>/shaders/shandy/include/<include>.glsl
```

The resource identifier exposed to common code is the path relative to the
corresponding root, without the stage/include extension. For example,
`assets/example/shaders/shandy/post/blur.fsh` is exposed as
`example:post/blur` with stage `FRAGMENT`.

The adapter loads source text into the loader-neutral repository. Common code preprocesses includes from a captured source generation; the shader runtime then compiles and publishes registered programs through Minecraft's render-pipeline API. The loader adapter also exposes low-level fullscreen execution and compositing callbacks. These pieces are not yet connected to the declarative high-level `RenderPipeline`/`EffectPlan` API, and actual in-game output still requires smoke testing on the supported loader and renderer.


## 10. NeoForge shader resource loading (implemented)

The NeoForge adapter registers a client reload listener through
`AddClientReloadListenersEvent` on the mod event bus. It uses the same resource
layout and common source repository contract as Fabric:

```text
assets/<namespace>/shaders/shandy/<program>.vsh
assets/<namespace>/shaders/shandy/<program>.fsh
assets/<namespace>/shaders/shandy/include/<include>.glsl
```

The listener builds a complete immutable `ShaderSourceMap` and publishes it as
one new generation only after all resources have been read and validated.
The source repository is adapter-local, so each loader instance owns its own
generation sequence. Both adapters load source text into the common repository and use the shared preprocessing, compilation, pipeline-publication, and fullscreen-execution contracts. They do not yet automatically register or execute declarative effect plans.

The two adapters intentionally use their loader-native registration APIs:
Fabric's `ResourceLoader` and NeoForge's `AddClientReloadListenersEvent`.
Their public accessors expose the same common
`ShaderSourceRepository.Snapshot` type. Both adapters use the shared
preprocessing and shader-runtime contracts to compile registered programs,
publish pipeline leases, and expose low-level fullscreen rendering and
compositing. Neither adapter currently provides automatic execution of the
common declarative effect pipeline.


## 13. Loader-neutral GLSL include preprocessing (implemented)

The common runtime provides `GlslIncludePreprocessor`. It accepts a root
shader identifier, source text, and one `ShaderSource` resolver (normally a
captured `ShaderSourceRepository.Snapshot`). It expands complete-line
`#include "namespace:path"` directives recursively. Include IDs are absolute
Shandy resource IDs; relative paths, macro-generated directives, and angle
bracket syntax are intentionally unsupported in this initial contract.

The preprocessor reports malformed directives, invalid IDs, missing includes,
cycles, and nesting beyond 64 levels. A failed result has no expanded source.
Successful results include an output-line-to-original-resource/line map for
compiler diagnostics. It does not inject GLSL `#line` directives, compile
GLSL, allocate native shaderc include objects, or change source snapshot
ownership. Callers must use one immutable snapshot throughout preprocessing.


## 14. Shader-source generation leases (implemented)

`ShaderSourceRepository.acquire()` returns a `SnapshotLease` for the currently
published immutable generation. Compilation work that can access generation-
owned native objects must hold this lease until all asynchronous compiler work
has completed. Publishing a replacement retires the previous generation:
new acquisitions see only the replacement, while existing leases may continue
using the retired snapshot.

Adapters may publish a generation with a disposer using
`publish(sourceMap, disposer)`. The disposer is invoked exactly once after the
generation is retired and its final lease closes. This is the ownership hook
for future native include caches (such as shaderc include-result allocations).
Repository shutdown retires the active generation and waits for outstanding
leases before disposal. Plain `snapshot()` remains available for immutable
Java-only source data, but it does not extend native-resource lifetime.

The lease protects lifetime; it does not make a compiler thread-safe, cancel
compilation, or permit use after the lease closes. A caller must close the
lease only after every task using the snapshot has completed.


## 15. Complete shader-program preprocessing (implemented)

`ShaderProgramPreprocessor` prepares a program identified by one
`ShaderResourceId`. It resolves the vertex and fragment stages from the same
`ShaderSource` instance, expands Shandy include directives in both stages,
and returns immutable preprocessed stage text with source-line mappings.
Missing stages and include failures are returned as structured diagnostics;
a partial program is never returned as successful.

The preprocessor is synchronous and loader-neutral. The caller controls the
source-generation boundary: use one captured snapshot for both stages, and
hold a `SnapshotLease` around the later asynchronous compiler operation if
that operation can access generation-owned resources. Program preprocessing
does not compile GLSL, reflect descriptors, allocate GPU objects, or imply
that a shader is renderable.


## 16. Built-in effect plan resolution (implemented)

`EffectPlans.resolve(RenderPipeline)` performs a CPU-only, all-or-nothing
resolution of each ordered effect descriptor through `BuiltinEffectCatalog`.
A successful `EffectResolution` contains an immutable `EffectPlan` with the
original source/target and each effect paired with its bundled
`ShaderResourceId`. Unsupported effect IDs are collected in declaration
order and no partial plan is returned.

This stage does not compile the program, inspect shader reflection, determine
render-hook compatibility, allocate intermediate targets, or execute GPU
commands. In particular, a pipeline containing grayscale followed by blur
currently fails resolution as a whole; Shandy does not silently drop blur.


## 17. Fullscreen execution planning (implemented)

`FullscreenEffectPlans.resolve(EffectPlan)` adapts a resolved descriptor
plan to the currently implemented adapter resource contract. It supports a single fullscreen pass through `resolve` and ordered multi-pass chains through `resolveChain`, for `WORLD` input and `SCREEN` output. The chain planner assigns alternating A/B targets and records the final buffer for composition. Other source/target combinations are rejected rather than silently treated as world post-processing. Fabric and NeoForge adapters execute the resolved plan; actual in-game rendering remains subject to smoke testing.


## 18. Loader-independent fullscreen effect controller (implemented)

`FullscreenEffectController` owns the common orchestration for one resolved
fullscreen effect plan. On installation it asks the loader backend to register
the effect program with `FULLSCREEN_COLOR`, the identity composite program
with `COLOR_ONLY`, and a synchronous frame listener. For each frame it
acquires both pipeline leases, creates a sampler, executes the effect pass,
and composites the intermediate result to the screen. If either pipeline is
not ready, it skips that frame and releases any lease it did acquire.

The controller never retains a callback-scoped frame snapshot, pipeline lease,
or sampler. All are used and released within the synchronous callback. Closing
the controller unregisters its listener; program registration remains owned by
the loader shader runtime because programs may be shared by multiple clients.

The controller is backend-neutral and covered by fake-backend lifecycle tests.
The Fabric and NeoForge backend adapters that connect it to their respective
runtime services and render-target events are a separate integration step.


## 19. Loader fullscreen adapters (implemented)

The common controller is now connected to concrete loader APIs:

- Fabric: `FabricFullscreenEffects.install(FullscreenEffectPlan)`
- NeoForge: `NeoForgeFullscreenEffects.install(FullscreenEffectPlan)`

Both adapters delegate program registration and pipeline acquisition to their
loader's shader runtime service, create the loader's fullscreen sampler, route
the callback snapshot through the existing fullscreen render/composite methods,
and unregister the exact listener when the controller is closed.

The loader runtime services treat repeated registration of the same shader ID
with the same render-pass profile as idempotent. Attempting to register the same
ID with a different profile fails explicitly. Program registrations remain
owned by the loader runtime service until client shutdown.

The loader-facing APIs are used by the common `Shandy.postProcessing()` facade. It resolves one effect to `FullscreenEffectPlan` and multiple effects to `FullscreenEffectChainPlan`, then delegates to the matching loader backend.


## 20. Common post-processing facade (implemented)

Client mods can use the loader-independent facade without importing Fabric,
NeoForge, Minecraft GPU, or shader-runtime types:

```java
var session = Shandy.postProcessing()
        .add(Effects.grayscale())
        .enable();

// Later, on the render thread:
session.close();
```

The loader entrypoints install their corresponding backend during Shandy
bootstrap. The facade builds a world-to-screen declarative pipeline, resolves
it through `EffectPlans` and `FullscreenEffectPlans`, and delegates the
validated plan to the loader adapter. `enable()` and `Session.close()` must
run on the Minecraft render thread because installation and listener removal
touch loader-owned rendering state.

The facade accepts ordered effect chains when every effect resolves to a bundled executable shader. `Effects.grayscale()`, `Effects.invert()`, `Effects.sepia()`, and `Effects.vignette(strength)` have bundled programs and can be composed in one chain. Vignette's scalar is uploaded as an encoder-scoped uniform-buffer slice. Blur, bloom, and other unresolved descriptors fail explicitly.

The returned `PostProcessing.Session` removes its frame listener through the single-effect or chain controller. It does not unregister shared shader programs; those remain owned by the loader shader runtime. The API hides shader and GPU implementation details from ordinary callers. Render-stage selection, broader effect coverage, and in-game smoke-test coverage remain outstanding.


## 21. Ping-pong chain planning and loader execution (implemented; in-game verification pending)

`FullscreenEffectPlans.resolveChain(EffectPlan)` now produces a deterministic,
CPU-only pass assignment for an ordered world-to-screen effect sequence.
Pass zero reads the borrowed scene input and writes buffer A; subsequent
passes alternate A and B. Every pass reads the previous pass output, and the
plan records which buffer must be composited to the screen. The immutable plan
validates dependency continuity, final-buffer identity, and read/write
non-aliasing before any GPU allocation is considered.

The common chain controller and both loader adapters now execute this plan using two owned ping-pong targets. The controller acquires every effect and composite pipeline lease before drawing, routes passes in order, composites the final buffer, and releases all frame resources. The catalog still provides only grayscale, so repeated grayscale is an execution validation case rather than a meaningful multi-effect product feature. In-game smoke testing remains outstanding.


## 22. Transactional fullscreen target-pair ownership (implemented)

The common runtime provides `FullscreenTargetPair<T>` for loader adapters
that need two same-sized, distinct intermediate targets. Creation is atomic:
if B cannot be created, A is closed and the old pair remains untouched. On a
successful resize, the replacement pair is published before the old pair is
retired. Closing attempts both resources even if one close operation fails.

The owner is loader-neutral and does not allocate GPU resources itself. Its
factory must obey the platform graphics-thread requirements. It is not yet
wired into Fabric or NeoForge frame snapshots; the active render path still
uses one intermediate target and the public facade still rejects effect chains.


## 23. Loader-neutral effect-chain orchestration (implemented)

`FullscreenEffectChainController` manages callback registration and frame-scoped
pipeline leases for a `FullscreenEffectChainPlan`. It acquires every pass and
composite pipeline before the first draw; if any generation is unavailable, it
skips the whole frame rather than rendering a partial chain. It then dispatches
passes in plan order, composites the declared final buffer, and releases the
sampler and all leases even when a pass fails.

The backend receives the callback snapshot and each pass assignment. Fabric and NeoForge implement this contract through their loader shader runtime, RenderPearl fullscreen pass, and target-pair owners. The public facade routes multiple resolved effects to this controller. This is source/build-verified integration, not yet proof of visible in-game output.


## 24. Ping-pong callback resource contract

`FullscreenChainTargetSnapshot<T>` is the loader-neutral borrowed-view
contract for a chain callback: it carries the Minecraft scene input and two
distinct intermediate views, and maps a planned pass input/output to those
views without exposing GPU types to common code.

Both loader modules now have a transactional `MinecraftFullscreenTargetPair`
owner. It allocates both RGBA8 targets before publishing a replacement; if
allocation of the second target fails, the first new target is retired and the
previous pair remains active. The pair is wired into dedicated chain callbacks on both loaders. The callbacks expose borrowed scene/A/B views, validate callback identity and resource compatibility, execute each planned pass, and composite the final buffer. Single-effect callbacks remain separate and cannot be registered while a chain callback is active.


## 25. Live effect-chain parameter updates (implemented)

PostProcessing.Session.updateParameters(List<RenderEffect>) updates the parameter
values of an installed multi-pass chain without rebuilding or re-registering
its shader pipelines. The replacement list must preserve the installed effect
count, IDs, and order. Each descriptor is resolved through the active effect
registry and packed through its registered parameter schema before publication;
invalid input leaves the previous parameter generation untouched.

FullscreenEffectChainController stores an immutable list of packed parameter
blocks in an AtomicReference. A frame captures that list once before acquiring
pipelines, so every pass in that frame observes one coherent parameter
generation. An update racing with a frame takes effect on a subsequent frame;
it does not mutate a block already being uploaded by the current frame.

This live-update capability applies to both single-effect and ordered multi-pass
sessions. A single-effect session accepts exactly one descriptor; a chain
session accepts one descriptor per installed pass. The API changes numeric
parameters only: it cannot add/remove/reorder effects or change shader program
identity. Invalid values, unknown parameters, changed IDs, and changed chain
lengths are rejected before the new values become visible.

## 26. Live effect-chain replacement

PostProcessing.Session.updateEffects(List<RenderEffect>) replaces the complete
ordered chain of an already-installed chain session. The operation is an atomic
replacement primitive rather than a sequence of visible add/remove operations.
The replacement must resolve entirely to supported world-to-screen effects and
must preserve the session's source, screen target, and composite program.

The controller prepares a new immutable generation before publishing it:
all effect descriptors and parameter schemas are resolved, unique program IDs
are deduplicated, and every required registration lease is acquired. If
validation or acquisition fails, newly acquired leases are rolled back and the
previous generation remains active. A successful publication makes the new
generation visible to subsequent frames.

Each frame retains one generation for its entire execution. Replacing or
closing a generation releases its owner reference, but its shader registrations
remain alive until all frames that already retained it finish. This prevents a
frame from observing a mixture of old and new pass lists or using a program
whose registration has already been retired.

Replacement is render-thread-only in the current Fabric and NeoForge adapters,
because acquiring and releasing registrations can create or retire GPU-backed
shader runtimes. Parameter-only updates remain thread-safe and do not require
program registration. A chain session can change its pass count, order, and
effect identities; switching between the single-effect and chain controller
types is not supported by this operation. The single-effect session continues
to use updateParameters for its one installed effect.


## Compute shader declarations

The common shader-source catalog accepts `.csh` assets as
`ShaderStage.COMPUTE`, and `ComputeShaderPreprocessor` expands the same
loader-neutral GLSL includes used by graphics stages. The compute pipeline
descriptor captures a shader ID, compute-only binding visibility, and positive
workgroup dimensions. These are source and declaration contracts only:
native compute pipeline compilation, device-limit validation, dispatch,
storage resource binding, and synchronization are still pending.
