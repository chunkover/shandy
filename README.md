# Shandy

<p align="center">
<img src="./assets/readme/screenshot1.png" width="49%">
<img src="./assets/readme/screenshot2.png" width="49%">
</p>

**Shandy is a shader-agnostic rendering framework for Minecraft mods.** Shandy aims to let mod developers declare, compose, validate, schedule, and execute rendering work through a consistent API. Built-in shader-optional effects are the accessible entry point; the rendering pipeline, resource lifecycle, and platform integration are the core product.

Shandy is not merely a collection of shader effects or a shader-loading helper. The long-term design includes a typed render graph, explicit resource lifetimes, lifecycle-aware execution, diagnostics, and carefully constrained optimization.

## Initial target

- Minecraft 26.4
- Java 25
- Fabric
- NeoForge
- Architectury Loom (no-remap) for Fabric-side multi-loader build coordination
- ModDevGradle for the NeoForge module

Architectury API is deliberately not a runtime dependency at this stage. The common rendering model remains independent of loader-specific abstractions.

## Project goals

- Provide a shader-optional high-level API for common rendering tasks.
- Provide a declarative pipeline model that can evolve into a typed render graph.
- Unify concepts across screen, HUD, world, entity, block, texture, and custom rendering domains without pretending they share identical Minecraft hooks.
- Validate graph dependencies and resource requirements before GPU allocation.
- Manage GPU resource ownership, render-thread access, reloads, resize, and teardown.
- Keep the public common API independent of Fabric and NeoForge implementation types.
- Support advanced custom passes and shaders as an escape hatch.
- Optimize only when correctness constraints are explicit and testable.

## Current status

**Early development; not yet a complete, verified in-game rendering framework.**

Implemented foundations currently include:

- loader-independent source/target/effect descriptors and an immutable ordered pipeline builder;
- common backend lifecycle, render-thread, capability, resource-ownership, lease, and invalidation contracts with unit tests;
- immutable shader source snapshots, resource-pack ingestion on both loaders, GLSL include preprocessing, and paired vertex/fragment program preparation;
- per-program pipeline runtime management, asynchronous compilation coordination, reload publication, and cache leases;
- Fabric and NeoForge fullscreen target adapters, an owned resizable RGBA8 intermediate target, fullscreen-triangle execution, and an explicit composition path back to Minecraft's main color target;
- bundled copy, grayscale, invert, sepia, saturation, parameterized vignette, and separable Gaussian blur shader programs with common descriptor-to-resource bindings;
- a GitHub Actions build for both loader variants.

Important limits:

- The common `Shandy.postProcessing()` facade is now connected to both loader adapters. It can install the bundled grayscale fullscreen effect without exposing shader or GPU APIs to callers.
- Both loader adapters now execute ordered chains through two owned ping-pong targets. The high-level facade resolves and installs chains when every effect has a bundled shader program. Grayscale, invert, sepia, saturation, vignette, and Gaussian blur are available in chains; Gaussian blur expands to horizontal and vertical passes.
- `Effects.grayscale()`, `Effects.invert()`, `Effects.sepia()`, `Effects.saturation(multiplier)`, `Effects.vignette(strength)`, and `Effects.blur(radius)` have bundled shader bindings and can be combined in ordered chains. Blur expands into horizontal and vertical Gaussian-weighted passes with a radius from 0 (exclusive) to 16 pixels. `bloom` remains a descriptor without an executable bundled program.
- Call `enable()` and close the returned session on Minecraft's render thread. The current implementation owns a frame listener and per-frame GPU resources for the session.
- Fabric has a user-confirmed visible fullscreen effect and ordered two-pass chain smoke test. The newly added blur and saturation shaders still need visual verification, and NeoForge runtime output remains unverified.
- Render-stage coverage is incomplete. Fabric's current hook and NeoForge's current hook are not semantically identical final-frame stages.
- A typed render-graph compiler, transient resource lifetime planner, unified texture/buffer scheduling model, and first native fullscreen color-pass execution path are implemented. The current native execution subset is intentionally narrow; general attachment semantics, broad render-domain support, and alternate-renderer compatibility remain incomplete.
- Vulkan descriptor layouts, pools, descriptor writes, compute pipeline creation, and dispatch recording have implementation foundations, but end-to-end GPU compute output, queue-family ownership transfer, and device-format capability coverage have not been verified. These capabilities are not advertised as generally available.

A successful Gradle build proves source and dependency compatibility for the build tasks; it does not prove that a rendering effect appears correctly in-game. See [ROADMAP.md](ROADMAP.md) and the design documents for milestone status and acceptance criteria.

## Quick start (current limited implementation)

After Shandy has initialized on Fabric or NeoForge, a client-side mod can install the bundled grayscale effect:

```java
var grayscale = Shandy.postProcessing()
        .add(Effects.grayscale())
        .enable();

// When the effect is no longer needed, close the session on the render thread.
grayscale.close();
```

`enable()` supports world-to-screen effect chains when every requested effect has a bundled shader program, and must be called on the render thread. Grayscale, invert, sepia, saturation, vignette, and blur are available. For example, `.add(Effects.blur(6.0))` expands to two internal passes. Bloom is not yet executable.

## Modules

- `common`: loader-independent API, effect descriptors, pipeline models, validation, and runtime lifecycle contracts.
- `fabric`: Fabric entrypoint, resource reload integration, GPU pipeline compiler, and Fabric rendering adapter.
- `neoforge`: NeoForge entrypoint, resource reload integration, GPU pipeline compiler, and NeoForge rendering adapter.

## Design documentation

Read these before changing architecture or public APIs:

- [Product vision](docs/PRODUCT_VISION.md)
- [Competitive analysis](docs/COMPETITIVE_ANALYSIS.md)
- [Architecture](docs/ARCHITECTURE.md)
- [Render graph design](docs/RENDER_GRAPH_DESIGN.md)
- [Rendering lifecycle](docs/RENDER_LIFECYCLE.md)
- [Minecraft 26.4 rendering research](docs/MINECRAFT_26_4_RENDERING_RESEARCH.md)
- [API design](docs/API_DESIGN.md)
- [Architecture decisions](docs/DECISIONS.md)
- [Fullscreen shader examples](docs/FULLSCREEN_SHADER_EXAMPLES.md)
- [Effect parameter binding](docs/EFFECT_PARAMETER_BINDING.md)
- [Community effect extensions](docs/COMMUNITY_EFFECT_EXTENSIONS.md) — add namespaced GLSL effects through the provider API
- [Community effect consumer example](examples/community-effect/README.md) — runnable Fabric mod with provider registration and parameterized GLSL resources
- [Loader runtime integration](docs/LOADER_RUNTIME_INTEGRATION.md)
- [Client runtime smoke testing](docs/CLIENT_RUNTIME_SMOKE_TESTING.md) — client-launch, GPU-submission, reload, and visual-verification acceptance gates
- [Contributor and AI agent guide](CONTRIBUTING.md)
- [Roadmap](ROADMAP.md)

## Design principles

1. High-level APIs should cover common use cases without requiring callers to write GLSL.
2. Shader-optional does not mean shader-free internally.
3. Advanced users must be able to define custom rendering work.
4. A unified API must preserve the real differences between Minecraft render domains.
5. Minecraft and loader internals stay behind platform adapters.
6. Pipeline construction and validation must not allocate GPU resources.
7. Resource ownership, thread affinity, and invalidation must be explicit.
8. Optimizations must preserve declared semantics unless an explicitly approximate quality mode is selected.
9. Performance and compatibility claims require reproducible tests.
10. A descriptor compiling is not evidence that its effect is executed.

## License

Shandy is licensed under the [Apache License, Version 2.0](LICENSE).
See [NOTICE](NOTICE) for attribution notices.
