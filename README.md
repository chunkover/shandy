# Shandy

Shandy is a developer-oriented rendering framework for Minecraft mods.

Its goal is to make common rendering effects and composable render pipelines accessible through a high-level Java API, while retaining an escape hatch for custom shaders and lower-level rendering work.

## Project goals

- Provide a shader-optional API for common visual effects.
- Expose a declarative API for composing rendering passes.
- Manage GPU-backed resources and reload lifecycles safely.
- Keep the public API independent of loader-specific types.
- Support Fabric and NeoForge through platform adapters.
- Allow advanced users to supply custom shaders when needed.

## Status

**Early development.** The repository currently contains the initial API and architecture foundation. It is not yet a working in-game mod: Minecraft integration, actual GPU execution, loader adapters, and compatibility testing are still pending.

## Planned modules

- `common`: loader-independent public API and pipeline model.
- `fabric`: Fabric entrypoint and rendering adapter.
- `neoforge`: NeoForge entrypoint and rendering adapter.
- `examples`: example mod demonstrating API usage.

## Design principles

1. High-level APIs should cover common use cases without requiring GLSL.
2. Advanced users must be able to drop down to custom shader and render-pass APIs.
3. Minecraft and loader internals must stay behind adapter boundaries.
4. Pipeline validation should happen before GPU resources are allocated.
5. Optimizations must preserve rendering semantics unless explicitly documented otherwise.

## License

License selection is pending.
