# Shandy

Shandy is a shader-agnostic rendering framework for Minecraft mods.

Its goal is to make common rendering effects and composable render pipelines accessible through a high-level Java API, while retaining an escape hatch for custom shaders and lower-level rendering work.

## Initial target

- Minecraft 26.4
- Java 25
- Fabric
- NeoForge
- Architectury Loom (no-remap)

Architectury Loom coordinates the multi-loader build. Architectury API is deliberately not a runtime dependency at this stage; the rendering core should remain independent of loader-specific abstractions.

## Project goals

- Provide a shader-optional API for common visual effects.
- Expose a declarative API for composing rendering passes.
- Manage GPU-backed resources and reload lifecycles safely.
- Keep the public API independent of loader-specific types.
- Support Fabric and NeoForge through platform adapters.
- Allow advanced users to supply custom shaders when needed.

## Status

**Early development.** The repository currently contains a loader-independent pipeline description API and initial Fabric/NeoForge mod entrypoints. It is not yet a usable in-game rendering framework: no GPU effects are executed yet, and rendering hooks, backend lifecycle, resource management, and compatibility testing remain to be implemented.

## Modules

- `common`: loader-independent public API and pipeline model.
- `fabric`: Fabric entrypoint and rendering adapter.
- `neoforge`: NeoForge entrypoint and rendering adapter.

## Design principles

1. High-level APIs should cover common use cases without requiring GLSL.
2. Advanced users must be able to drop down to custom shader and render-pass APIs.
3. Minecraft and loader internals must stay behind adapter boundaries.
4. Pipeline validation should happen before GPU resources are allocated.
5. Optimizations must preserve rendering semantics unless explicitly documented otherwise.

## License

License selection is pending.
