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

These classes describe intent only. They do not register a Minecraft render stage, compile a graph, allocate a framebuffer, bind a shader, or execute an effect.

## 3. API layers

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

## 4. API design rules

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

## 5. Illustrative API sketches (not implemented)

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

## 6. Error and capability model

Prefer explicit validation and capability results over late failures deep inside rendering code. A diagnostic should identify:

- the unsupported operation;
- the requested render domain or stage;
- the missing capability or unavailable input;
- the affected pass;
- a practical resolution when one exists.

Do not silently substitute a visually different effect.

## 7. Examples are part of API design

Every public API feature should be exercised by a small consumer example mod. The example should compile against the published API rather than reaching into Shandy internals. This is the best way to detect whether the API is actually usable by another mod author.
