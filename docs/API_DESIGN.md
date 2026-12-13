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
- `Effects`: static factories for initial blur, bloom, and vignette descriptors.
- `RenderPipeline`: immutable source/effect/target description.
- `RenderPipelines`: builder for the current descriptor model.

These classes describe intent only. They do not compile a graph, allocate a framebuffer, bind a shader, or execute an effect. The common API now also defines `ShaderResourceId` (validated `namespace:path` identity) and `ShaderStage` (`VERTEX`, `FRAGMENT`), while the runtime defines the loader-neutral `ShaderSource` lookup contract. These types establish resource identity and source lookup only: no resource-pack integration, GLSL compilation, reflection, uniform binding, or GPU pipeline execution is implemented yet. The runtime also includes `RenderTargetSnapshot<T>`, a frame-scoped metadata wrapper for a borrowed platform color view. Fabric and NeoForge expose loader-specific synchronous callbacks for the Minecraft main world color target; the snapshot is valid only for the duration of the callback.

### Shader source snapshots and reload publication

`ShaderSourceMap` is an immutable in-memory collection of stage sources and GLSL includes. `ShaderSourceRepository` atomically publishes a fully prepared map as a monotonically increasing generation. A compilation must capture one `ShaderSourceRepository.Snapshot` and resolve all of its stages/includes through that snapshot; it must not repeatedly query the repository during one compile. Publishing a later generation does not mutate snapshots already held by in-flight compilation work. Resource I/O, loader reload listener registration, native include objects, GLSL compilation, and GPU pipeline creation remain adapter/runtime responsibilities.

## 3. Loader-specific frame input callbacks

The Fabric module exposes `FabricRenderTargetEvents.registerMainColorTargetListener(...)`, invoked from Fabric API 0.169.3+26.4 `LevelRenderEvents.AFTER_RENDER_PASS`. The NeoForge module exposes `NeoForgeRenderTargetEvents.registerMainColorTargetListener(...)`, invoked from `RenderLevelStageEvent.AfterLevel` on NeoForge 26.4.x. Both provide a `RenderTargetSnapshot<GpuTextureView>` for the main color view.

This is intentionally a borrowed, synchronous callback API, not a durable resource handle. The view must not be retained, closed, or used by work deferred beyond the callback. The callback does not guarantee that the target contains every later overlay/OIT stage, nor does it create a render pass. The adapters are separate because their hook contracts differ.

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

The adapter currently loads source text only. It does not preprocess includes,
invoke Minecraft's shader compiler, allocate a pipeline, or draw a frame.
NeoForge resource reload integration is not implemented yet. The loader-neutral
repository and immutable snapshot contract are shared by both adapters.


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
generation sequence. Both adapters currently load source text only; include
preprocessing, shader compilation, GPU pipeline creation, and drawing remain
future work.

The two adapters intentionally use their loader-native registration APIs:
Fabric's `ResourceLoader` and NeoForge's `AddClientReloadListenersEvent`.
Their public accessors expose the same common
`ShaderSourceRepository.Snapshot` type.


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
