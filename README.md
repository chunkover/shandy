# Shandy

**Shandy is a shader-agnostic rendering framework for Minecraft mods.**

Shandy is intended to help mod developers declare, compose, validate, schedule, and execute rendering work through a consistent API. Built-in effects are an accessible entry point; the rendering pipeline, resource lifecycle, and platform integration are the core product.

Shandy is not merely a collection of shader effects or a shader-loading helper. The long-term design includes a typed render graph, explicit resource lifetimes, lifecycle-aware execution, diagnostics, and carefully constrained optimization.

## Initial target

- Minecraft 26.4
- Java 25
- Fabric
- NeoForge
- Architectury Loom (no-remap) for the Fabric-side multi-loader build coordination
- ModDevGradle for the NeoForge module

Architectury API is deliberately not a runtime dependency at this stage. The common rendering model should remain independent of loader-specific abstractions.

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

**Early development; not yet an in-game rendering framework.**

The repository currently contains:
- a loader-independent descriptor API for render sources, targets, effects, and ordered pipelines;
- initial unit tests for pipeline construction and parameter validation;
- loader-neutral backend lifecycle, capability, and render-thread contracts with pure unit tests;
- Fabric and NeoForge mod entrypoints;
- a GitHub Actions build for both loader variants.

The last confirmed successful build is commit `284a716`; CI for the latest runtime-contract changes is still being verified. No GPU effects are executed yet. Render hooks, backend execution, graph compilation/scheduling, GPU resource management, entity isolation, and renderer compatibility testing remain future work.

## Modules

- `common`: loader-independent API, effect descriptors, pipeline models, and validation.
- `fabric`: Fabric entrypoint and future Fabric-specific rendering adapter.
- `neoforge`: NeoForge entrypoint and future NeoForge-specific rendering adapter.

## Design documentation

Start here before changing architecture or public APIs:

- [Product vision](docs/PRODUCT_VISION.md) — what Shandy is, who it serves, and what it is not.
- [Competitive analysis](docs/COMPETITIVE_ANALYSIS.md) — overlap with Veil, Satin, VFXWeaver, and Nebuperl; conservative differentiation claims.
- [Architecture](docs/ARCHITECTURE.md) — module boundaries, layers, lifecycle, and constraints.
- [Render graph design](docs/RENDER_GRAPH_DESIGN.md) — proposed pass, resource, validation, scheduling, and optimization model.
- [Rendering lifecycle](docs/RENDER_LIFECYCLE.md) — backend states, render-thread rules, ownership, invalidation, and teardown.
- [Minecraft 26.4 rendering research](docs/MINECRAFT_26_4_RENDERING_RESEARCH.md) — version-specific Fabric/NeoForge integration findings and unresolved API questions.
- [API design](docs/API_DESIGN.md) — existing API versus illustrative future API.
- [Architecture decisions](docs/DECISIONS.md) — durable decisions and constraints for contributors.
- [Contributor and AI agent guide](CONTRIBUTING.md) — repository workflow and implementation rules.
- [Roadmap](ROADMAP.md) — implementation milestones and acceptance criteria.

## Design principles

1. High-level APIs should cover common use cases without requiring callers to write GLSL.
2. Shader-optional does not mean shader-free internally.
3. Advanced users must be able to define custom rendering work.
4. A unified API must preserve the real differences between Minecraft render domains.
5. Minecraft and loader internals stay behind platform adapters.
6. Pipeline construction and validation must not allocate GPU resources.
7. Resource ownership, thread affinity, and invalidation must be explicit.
8. Optimizations must preserve declared semantics unless an explicitly approximate quality mode is selected.
9. Claims about performance and compatibility require reproducible tests.

## License

License selection is pending.
