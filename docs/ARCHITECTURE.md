# Architecture

## Goals

Shandy is a Minecraft rendering framework, not a collection of shader files. It aims to offer a shader-optional high-level API while keeping lower-level extension points available to advanced mod developers.

## Module boundaries

- **common** owns loader-independent API types, effect descriptors, pipeline models, and validation.
- **fabric** owns Fabric entrypoints, Minecraft rendering hooks, and the Fabric implementation of the rendering backend.
- **neoforge** owns NeoForge entrypoints, Minecraft rendering hooks, and the NeoForge implementation of the rendering backend.
- **examples** contains a small consumer mod used to validate the public developer experience.

Architectury Loom is intended to coordinate the multi-loader build. Architectury API may be used where it provides useful loader-neutral services, but the rendering core must not depend on Architectury-specific rendering abstractions.

## Rendering layers

1. **High-level API** — built-in effects and convenient Java entrypoints.
2. **Pipeline model** — ordered passes, sources, destinations, validation, and eventually graph scheduling.
3. **Rendering core** — backend contracts, render-pass execution, shader and texture abstractions, resource lifetime.
4. **Platform adapters** — Minecraft-version- and loader-specific integration.

## Important constraints

- The current API describes pipelines; it does not execute them yet.
- No GPU resource may be allocated while a pipeline is being built.
- Resource creation and destruction must occur on the appropriate render thread.
- Resource reload and window resize must invalidate or recreate dependent resources.
- Unsupported effects must fail clearly rather than silently rendering incorrectly.
- Compatibility with Sodium and Iris must be tested explicitly; it must not be assumed.
- The public common API should avoid exposing Fabric, NeoForge, Mixin, or Minecraft implementation classes unless a low-level escape hatch explicitly requires them.

## Initial implementation scope

The first milestone establishes a pure-Java pipeline description and effect descriptors. The next milestone adds a backend contract and a minimal in-game pass on one Minecraft version, then ports that integration to the second loader.
