# Shandy Product Vision

> Status: design direction, not a statement of implemented functionality.
> Last reviewed: 2026-12-13

## 1. Product definition

Shandy is a **shader-agnostic rendering framework for Minecraft mod developers**.

Shandy is not primarily an effect pack, a shader collection, a shader loader, or a visual-effects editor. Its intended product is a reusable rendering foundation through which other mods can describe, compose, validate, schedule, execute, and inspect rendering work.

The key abstraction is not "call this shader". It is:

1. Declare what visual result is wanted.
2. Declare which scene data or render-stage output the work consumes.
3. Declare the transformations and outputs.
4. Let Shandy validate dependencies and resource requirements.
5. Let Shandy schedule the work against the Minecraft rendering lifecycle.
6. Let Shandy manage transient GPU resources and invalidation.
7. Let Shandy apply semantics-preserving optimizations where it can prove they are safe.
8. Expose diagnostics when the requested work cannot be represented or supported.

The long-term ambition is a small, Minecraft-native analogue of the *role* played by a modern rendering framework such as a render pipeline in a game engine. This is an analogy for architecture and developer experience, not a claim of feature parity with Unity URP or Unreal Engine.

## 2. Positioning and differentiation

"Make shaders easy to use" is useful, but insufficient as the product's main differentiator. Existing projects already provide high-level effects, shader helpers, post-processing, and visual authoring workflows.

Shandy should compete on the consistency and correctness of the rendering system beneath individual effects:

- a shared model for different render domains;
- an explicit, inspectable render graph rather than only a list of effect calls;
- typed resource inputs and outputs;
- lifecycle-aware transient and persistent resource management;
- validation before GPU allocation;
- deterministic scheduling and explicit ordering constraints;
- optimization based on declared semantics and resource lifetimes;
- stable loader-independent contracts with narrow Fabric and NeoForge adapters;
- diagnostics and profiling that help downstream mod authors understand what actually runs.

These are product hypotheses to validate with real integrations and benchmarks. They are not assertions that every competitor lacks these features.

## 3. The three developer experience levels

### Beginner: built-in effects

A mod author should be able to request a supported effect without writing GLSL or manually managing framebuffers.

Illustrative API only:

```java
var effect = RenderEffects.create()
    .blur(8)
    .bloom(0.7)
    .colorGrading(ColorPreset.CINEMATIC)
    .vignette(0.4)
    .build();
```

This is a desired direction, not the current API. The implementation must define parameter units, ranges, color-space behavior, quality controls, and supported render domains for each effect.

### Intermediate: declarative pipelines

A mod author should be able to assemble supported passes and resources without directly owning low-level GPU objects.

Illustrative API only:

```java
var pipeline = RenderPipeline.create()
    .source(RenderSource.WORLD)
    .effect(Effects.bloom())
    .effect(Effects.blur(4))
    .output(RenderTarget.SCREEN)
    .build();
```

The current repository has a smaller descriptor-oriented API with `RenderSource`, `RenderTarget`, `RenderEffect`, `RenderPipeline`, and `RenderPipelines`. The illustrative fluent syntax above must not be assumed to exist exactly as shown.

### Advanced: explicit low-level extension

Advanced users should be able to define custom passes, shader programs, bindings, formats, and resource requirements. The high-level API must not become a closed list of built-in effects.

A low-level escape hatch must still participate in lifecycle, dependency, validation, and diagnostics contracts where possible. Opaque custom work must declare the constraints that the optimizer cannot inspect.

## 4. Unified render domains

Shandy wants one conceptual model across multiple Minecraft render domains:

| Domain | Meaning | Important caveat |
| --- | --- | --- |
| Screen | GUI or full-screen composition | Must distinguish GUI coordinates from framebuffer pixels. |
| HUD | HUD elements and overlays | Ordering relative to vanilla and other mods matters. |
| World | World scene or world-stage output | The available inputs depend on the exact Minecraft render stage. |
| Entity | Entity-specific rendering or compositing | Requires entity identity, masks/depth/auxiliary data or a dedicated draw path; not equivalent to applying a screen filter. |
| Block | Block or block-entity rendering | Must define whether this means per-block material shading, selection/overlay, or a later compositing operation. |
| Texture | An explicit texture transformation | Requires defined ownership, format, dimensions, color space, and lifetime. |
| Custom | A mod-defined render domain or pass | Must declare inputs, outputs, and execution constraints. |

A unified API means consistent concepts and contracts, not pretending all domains are executed by the same hook. The adapters may need different Minecraft hooks and data paths.

### Targeting entities and blocks

An API such as `effect.applyTo(player)` is attractive but must not hide the underlying rendering problem. Entity-local effects can require one or more of:

- a dedicated entity render callback or stage;
- an object mask, stencil, depth, or ID buffer;
- a separate off-screen render of the target;
- a compositing pass that combines the isolated result with the scene;
- temporal history or motion data for certain effects.

Each strategy has different compatibility, performance, and visual limitations. Shandy must document the actual strategy and constraints per supported target. It must not imply that any screen-space effect can automatically become entity-local.

## 5. What Shandy is not

- Not a replacement for Minecraft's renderer.
- Not a promise of a universal GPU API across arbitrary graphics backends.
- Not a requirement that every user write or understand GLSL.
- Not an effect catalogue whose value is measured only by effect count.
- Not a node editor as its central differentiator.
- Not a compatibility guarantee with every renderer or shader mod.
- Not a reason to expose Minecraft internals in the common public API.

## 6. Product success criteria

A meaningful first release should demonstrate more than a successful Gradle build:

1. A third-party example mod can declare and run at least one real effect.
2. The same public API works on the supported Fabric and NeoForge targets, with adapter-specific differences documented.
3. The effect survives resource reload and window resize without stale GPU handles.
4. Invalid pipelines fail before allocating GPU resources.
5. Diagnostics identify unsupported stages, formats, capabilities, and failed passes.
6. The example demonstrates a high-level API and a lower-level custom pass.
7. A compatibility matrix records tested Minecraft, loader, renderer, and shader-mod combinations.
8. Performance claims are backed by reproducible measurements against a clearly stated baseline.

## 7. Current implementation reality

As of 2026-12-13:

- The repository has a multi-module Gradle build for `common`, `fabric`, and `neoforge`.
- The common module contains an initial immutable pipeline description API and effect descriptors.
- Initial API validation tests exist.
- Fabric and NeoForge entrypoints exist.
- GitHub Actions builds all loader variants successfully on the currently tracked commit.
- No in-game rendering pass is implemented yet.
- No GPU resource manager, render graph scheduler, shader execution backend, entity isolation path, or compatibility certification exists yet.

All diagrams, API sketches, and future-state descriptions in design documents are proposals unless explicitly marked implemented.
