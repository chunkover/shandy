# Competitive Landscape and Differentiation

> Status: public-information desk research; not an implementation audit.
> Research date: 2026-12-13
> Revisit this document before major positioning or roadmap decisions.

## 1. Why this document exists

Shandy's original "easy shader API plus effects" framing is not sufficiently differentiated. This document records the visible overlap with existing Minecraft projects so future contributors do not unknowingly rebuild an existing product or make unsupported superiority claims.

The comparison is based on public project pages and documentation available on the research date. It does not establish internal architecture, code quality, performance, maintenance capacity, or every feature available in every version.

## 2. Projects to understand

### Veil

Public positioning: an advanced rendering and game-engine utility collection for Minecraft mod developers.

Publicly documented areas include:

- color and theme utilities;
- easing functions;
- JSON-driven custom framebuffers;
- post-processing pipelines and texture binding;
- broad shader support;
- shader modification/injection;
- render-stage-related facilities;
- additional game-engine-oriented systems such as particles, deferred lights, and animated models.

Sources:
- Modrinth project: https://modrinth.com/mod/veil
- Veil wiki: https://github.com/FoundryMC/Veil/wiki
- Post-processing documentation: https://github.com/FoundryMC/Veil/wiki/PostProcessing

Implication for Shandy:

Veil already occupies substantial territory in advanced rendering infrastructure. Shandy must not claim that framebuffers, post-processing, shader injection, render stages, or advanced rendering utilities are unique ideas. A credible distinction would need to be demonstrated in the end-to-end public model: typed graph construction, resource lifetime analysis, cross-domain contracts, validation, scheduling, and safe optimization.

### Satin

Public positioning: a Fabric library that simplifies use of Minecraft's data-driven shader system.

Publicly documented areas include shader usage helpers and rendering callbacks, including callbacks around entity rendering, world rendering, resolution changes, and shader-effect rendering. Its published compatibility information is focused on older Minecraft lines and Fabric/Quilt.

Sources:
- Modrinth project: https://modrinth.com/mod/satin-api/
- Source repository: https://github.com/Ladysnake/Satin
- Shader documentation: https://github.com/Ladysnake/Satin/wiki/Data-driven-shaders

Implication for Shandy:

Satin is a useful example of a focused shader integration library. Shandy's scope is intentionally broader than making a particular vanilla shader mechanism easier to call. It should not dismiss Satin's value or infer that its approach is obsolete.

### VFXWeaver

Public positioning: a client-side VFX library/API for Minecraft with screen post-processing, camera effects, world overlays, entity effects, datapack definitions, network triggers, and a public Java API.

Public documentation also describes a browser-based visual node editor and a large built-in effect catalogue. The exact supported Minecraft lines and feature set are version-specific; the current public documentation at research time lists Minecraft 26.2, 26.1.x, and 1.21.11 lines.

Sources:
- Project site: https://artition.github.io/VFX-Weaver/latest/
- Getting started: https://artition.github.io/VFX-Weaver/latest/guide/
- Java API: https://artition.github.io/VFX-Weaver/latest/API/
- Visual node editor: https://artition.github.io/VFX-Weaver/latest/guide/editor/
- Modrinth: https://modrinth.com/project/HBhB8m4j

Implication for Shandy:

VFXWeaver directly overlaps with the beginner-facing part of the original concept: ready-made effects, API access, animation, entity/world effects, data-driven definitions, and visual authoring. Adding more built-in effects or a node editor alone is not a defensible differentiation strategy.

### Nebuperl

Public positioning: a GPU rendering library for Fabric on Minecraft 26.3, rebuilt around Minecraft's RenderPearl graphics API. Its documentation describes a framework rather than a ready-made effect pack; an optional presets module provides built-in visual effects.

Publicly documented capabilities include:

- validated fullscreen render graphs;
- pooled and automatically resized render targets;
- frame-history resources and mip pyramids;
- materials, parameters, and custom GLSL;
- GPU particle systems;
- composite effects combining particles, FX, decals, lights, trails, and sounds;
- world-anchored screen effects, mesh effects, and trails;
- decals, dynamic lights, voxel world copies/ray tracing, and world objects;
- Iris/shader-pack compatibility as a first-class goal;
- runtime diagnostics and optional Dear ImGui inspection.

The documentation inspected for this review identifies Minecraft 26.3 as its target. It does not establish current 26.4 or NeoForge support; re-check the project's release metadata before making version-specific claims.

Sources:
- Getting started: https://docs.nexusrealms.de/docs/nebuperl/getting-started/
- Render graphs: https://docs.nexusrealms.de/docs/nebuperl/render-graphs/
- Project documentation index: https://docs.nexusrealms.de/docs/nebuperl/

Implication for Shandy:

Nebuperl is a particularly important comparison. It already documents validated render graphs, pooled/resized targets, frame history, frame scheduling, custom materials, and a modular public API. Therefore, Shandy cannot differentiate itself merely by introducing a render graph, resource pooling, history buffers, or a custom shader API. Those are established features in a closely related Minecraft rendering framework.

The remaining plausible Shandy hypothesis is a deliberately loader-independent graph contract with explicit resource typing/ownership/semantic validation, mapped through genuinely native Fabric and NeoForge adapters (including use of each platform's supported frame-graph integration where available). This is only a hypothesis: the Nebuperl documentation does not prove that its internal model lacks those properties. A source-level comparison and equivalent implementation examples are required before making a superiority claim.

## 3. Comparison by publicly visible emphasis

| Capability / emphasis | Veil | Satin | VFXWeaver | Nebuperl | Shandy intended direction |
| --- | --- | --- | --- | --- |
| Shader integration | Strong | Core focus | Used by its VFX system | Core material/custom GLSL API | Low-level extension point, not the whole product |
| Built-in high-level VFX | Some data-driven facilities | Not its primary positioning | Strong, extensive catalogue | Optional presets module; core library emphasizes framework primitives | Useful entry point, not primary moat |
| Visual node editor | Not the central public positioning | No | Yes | Not documented in reviewed pages | Not a near-term differentiator |
| Datapack / network-driven effects | Data-driven systems exist | Not its primary positioning | Explicitly documented | Composite effects can be triggered from server; JSON/code authoring | Possible integration layer, not core |
| Render graph as a typed general-purpose execution model | Must be evaluated from its implementation; post pipelines are documented | Not its primary positioning | Node/effect authoring is documented; do not assume it is the same abstraction | Validated fullscreen render graphs documented; generality/type model needs source audit | Core architectural hypothesis |
| Resource lifetime analysis and transient allocation | Rendering resource facilities are documented; exact semantics require code study | Not primary positioning | Renderer internals require separate study | Pooled auto-resized targets and frame history documented; exact alias/lifetime semantics need source audit | Core architectural hypothesis |
| Cross-domain consistent contracts | Broad rendering tools are documented | Focused shader callbacks | Screen, world, entity, camera and other VFX domains documented | Screen/world effects, mesh effects, decals, lights and world objects documented | Core architectural hypothesis |
| Semantics-preserving graph optimization | Not established by this desk review | Not primary positioning | Not established by this desk review | Long-term research and implementation goal |
| Fabric + NeoForge | Public project listing documents both for current listed versions | Fabric/Quilt focus | Both documented | Reviewed docs identify Fabric / MC 26.3; NeoForge not established | Initial target |
| Loader-independent public core | Requires source audit | Fabric-centric | Requires source audit | Modular public API documented; loader independence requires source audit | Design goal |

This table is deliberately conservative. "Not established by this desk review" means the research did not verify the exact capability; it does not mean the project lacks it.

## 4. Shandy's proposed differentiation

The defensible hypothesis is narrower than before:

**Shandy aims to provide one loader-independent rendering-work contract with native loader adapters and explicit graph/resource semantics, rather than another single-loader VFX toolkit.**

Nebuperl demonstrates that render graphs, target pooling, frame history, scheduling, and custom materials already exist in the ecosystem. Those features are not differentiation by themselves. Shandy must prove that its cross-loader contract and validation semantics solve real integration problems that existing projects do not, without assuming competitors lack similar internals.

Its core should be a coherent pipeline model with the following properties.

### 4.1 Explicit, typed dataflow

A pass declares:

- named inputs and their resource types;
- named outputs and their resource types;
- dimensions and resolution policy;
- pixel format and color-space expectations;
- sample count and usage constraints where relevant;
- required capabilities;
- execution domain and valid render stages;
- ordering constraints and side effects;
- whether it is deterministic, cacheable, or safe to fuse.

The graph is validated as a whole before execution. An effect name alone is not sufficient to infer all of these properties.

### 4.2 Resource lifetime as a first-class concept

The graph compiler should be able to distinguish:

- imported resources owned by Minecraft or another mod;
- persistent resources owned by a pipeline or subsystem;
- transient resources created for one execution or frame;
- history resources retained across frames;
- externally exported resources whose lifetime escapes the graph.

This enables lifetime analysis and, later, safe transient-resource reuse. Reuse must never occur while two live values may overlap or while an external consumer retains a resource.

### 4.3 Scheduling and synchronization contracts

The execution plan must define which stage a pass belongs to, what it depends on, and what ordering constraints it imposes. A generic dependency graph does not automatically make Minecraft render hooks interchangeable. The platform adapter remains responsible for mapping valid graph regions onto real Minecraft stages.

### 4.4 Explicit semantic guarantees

Optimizations must be classified:

- **Semantics-preserving:** intended to produce the same defined result under the framework's equivalence rules.
- **Approximate / quality-changing:** intentionally changes quality or output, and must be opt-in or governed by an explicit quality policy.
- **Unsafe / unsupported:** cannot be applied because dependencies, side effects, or external state are unknown.

Pass fusion is not automatically safe merely because two shaders can be placed in one program. Blend state, sampling, color-space conversions, precision, ordering, and side effects can change results.

### 4.5 Cross-loader contract and native integration

The common model should describe rendering intent and constraints without exposing Fabric, NeoForge, or RenderPearl classes. Each adapter must map that model to the actual insertion points and resource contracts of its loader. This is not the claim that execution is identical: the adapters may expose different supported stages and capabilities. The value proposition is that downstream mods can target one honest API and receive precise capability/validation errors instead of loader-specific surprises.

This distinction must be validated with the same small consumer feature implemented and tested on both loaders. If the adapters cannot support equivalent semantics for a feature, the public API must express that difference rather than conceal it.

### 4.6 Diagnostics and observability

A useful framework should expose a graph dump, pass names, resource dimensions/formats, scheduling decisions, allocation/reuse decisions, unsupported capability reports, and per-pass timing where supported. Diagnostics are part of the developer product, not an afterthought.

## 5. What we must not claim

Until proven by implementation and testing, do not claim:

- Shandy is faster or architecturally superior to Veil, Satin, VFXWeaver, or Nebuperl.
- Competitors do not have render graphs or resource management.
- Shandy supports every render domain with identical behavior.
- Backend switching is fully transparent.
- All effects can be applied to arbitrary entities or blocks.
- Pass fusion always preserves output.
- A shaderless API means shaders are absent internally.
- Compatibility with Sodium, Iris, or other renderer mods is guaranteed.

## 6. Research follow-ups

Before a public feature comparison or first stable release:

1. Inspect source code and versioned docs for the exact competitor versions being compared.
2. Identify the actual graph representation, resource ownership model, invalidation behavior, scheduling constraints, and extension points in each.
3. Build small equivalent examples where possible rather than comparing marketing labels.
4. Record tested Minecraft version, loader, renderer, GPU, driver, and test scene.
5. Ask potential downstream mod authors which pain points remain unsolved by existing libraries.

## 7. Positioning statement

Suggested concise description:

> Shandy is a shader-agnostic rendering framework for Minecraft mods. It provides a common model for declaring rendering work, composing typed passes, validating dependencies, managing GPU resource lifetimes, and executing through loader-specific Minecraft adapters. Built-in effects are an accessible front end; the rendering pipeline is the core product.
