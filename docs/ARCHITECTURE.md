# Architecture

> This document describes current module boundaries and the intended architecture. Future-state components are proposals unless marked implemented.

## 1. Product architecture

Shandy is a Minecraft rendering framework, not a collection of shader files. Its purpose is to let downstream mods describe rendering work, compose it, validate it, schedule it against Minecraft's rendering lifecycle, execute it through a platform adapter, and manage its GPU resources.

The high-level effect API is only the front door. The central architectural asset is intended to be the render-work model and its execution/lifecycle contracts.

See:
- [Product vision](PRODUCT_VISION.md)
- [Competitive analysis](COMPETITIVE_ANALYSIS.md)
- [Render graph design](RENDER_GRAPH_DESIGN.md)
- [API design](API_DESIGN.md)

## 2. Target platform and build

Initial target:
- Minecraft **26.4**
- Java **25**
- Fabric
- NeoForge

Build integration:
- Fabric module uses Architectury Loom's no-remap variant.
- NeoForge module uses ModDevGradle.
- Architectury API is not a runtime dependency of the rendering core.

Minecraft and loader versions are pinned in `gradle.properties`. Do not casually upgrade these versions: rendering hooks and GPU APIs are version-sensitive and must be researched against the exact target version.

## 3. Modules and ownership

### `common`

Owns loader-independent public API types, effect descriptors, pipeline descriptions, graph validation, scheduling contracts, backend interfaces, and resource lifecycle contracts as these are implemented.

Must not directly depend on Fabric or NeoForge implementation classes. Avoid Minecraft client implementation classes in public common API unless a clearly documented low-level extension point requires them.

### `fabric`

Owns Fabric entrypoints, Fabric-specific Minecraft render hooks, event registration, and the Fabric implementation of backend contracts.

### `neoforge`

Owns NeoForge entrypoints, NeoForge-specific Minecraft render hooks, event registration, and the NeoForge implementation of backend contracts.

### Future `examples`

Should contain a small consumer mod that uses only the public API. It must prove that an external mod author can use Shandy without relying on internal classes.

## 4. Intended layers

```text
+---------------------------------------------------+
| High-Level API                                    |
| Built-in effects, convenience APIs, animation    |
+---------------------------------------------------+
| Pipeline / Render Graph                           |
| Typed resources, dependencies, validation, plan  |
+---------------------------------------------------+
| Rendering Core                                    |
| Backend contracts, execution, resource lifetime  |
+---------------------------------------------------+
| Minecraft Platform Adapters                       |
| Fabric hooks                 NeoForge hooks        |
+---------------------------------------------------+
| Minecraft rendering environment / GPU             |
+---------------------------------------------------+
```

This is a logical architecture, not a promise that Minecraft exposes identical functionality through both loaders or that the GPU API is fully interchangeable.

### Layer responsibilities

1. **High-level API:** convenient intent-oriented calls; built-in effect descriptors and defaults.
2. **Pipeline/graph:** explicit inputs/outputs, dependency graph, resource descriptors, validation, scheduling plan.
3. **Rendering core:** backend capability model, pass execution contracts, resource ownership and lifecycle.
4. **Platform adapters:** map graph work onto real Minecraft render stages, obtain external inputs, and implement loader-specific lifecycle integration.

## 5. Unified render domains

The intended conceptual domains are Screen, HUD, World, Entity, Block, Texture, and Custom.

A shared vocabulary does not mean a single hook can handle all of them:
- Screen and HUD have different ordering and coordinate concerns.
- World work depends on the exact world-render stage and available scene buffers.
- Entity-local work may require object masks, depth/ID data, a separate render, or compositing.
- Block work must distinguish material rendering from overlays or post-render compositing.
- Texture work requires explicit resource ownership, format, dimensions, color space, and lifetime.
- Custom work must declare its dependencies and side effects.

The API must report unsupported target/stage combinations rather than silently applying an effect to a different domain.

## 6. Backend and render-thread contracts

Implemented common runtime contracts in `dev.chunkover.shandy.runtime`:
- `BackendState` and `BackendLifecycle` define and validate backend lifecycle transitions;
- `RenderCapability` and immutable `BackendCapabilities` report explicitly supported features;
- `RenderThreadExecutor` defines render-thread detection, task submission, and a fail-fast assertion;
- `DelegatingRenderThreadExecutor` implements dispatch/future semantics;
- Fabric and NeoForge adapters delegate to the Minecraft client event loop;
- `RenderBackend` is the loader-neutral backend SPI;
- `AbstractRenderBackend` enforces render-thread lifecycle transitions and retryable cleanup;
- `ResourceEpoch` / `ResourceEpochToken` provide generation-based stale-handle detection;
- `ResourceHandle`, `ResourceOwner`, and `ResourceLifetime` describe opaque resources without exposing GPU objects;
- `ResourceRegistry<T>` and `ResourceLease<T>` provide lease-aware registration, unregistration, invalidation, and deferred destruction for owned resources; registry-scoped UUIDs reject cross-registry handles. `AbstractRenderBackend` integrates a registry and routes destroyers through its `RenderThreadExecutor`, while exposing resource operations without exposing the registry instance.

These are common contracts and lifecycle primitives. Fabric and NeoForge now each have a concrete first `AbstractRenderBackend` adapter. On the first valid world-render callback, each adapter allocates a 1×1 RGBA8 texture/view, records and submits a RenderPearl clear pass, then releases the resource through the common lease-aware registry. The probe runs once per client session, is guarded by both Minecraft's client-thread adapter and `RenderSystem.assertOnRenderThread()`, and logs/disables itself on failure. It deliberately does not modify the visible framebuffer.\n\nBoth loader modules also synchronously expose a frame-scoped borrowed main-color `GpuTextureView`: Fabric uses `AFTER_RENDER_PASS`, while NeoForge uses `RenderLevelStageEvent.AfterLevel`. The view is valid only during the listener callback. Fabric and NeoForge render-thread executor adapters delegate to `Minecraft.isSameThread()` and `Minecraft.execute(Runnable)`; they do not create an independent thread. The GPU probe compiles for both loader variants, but has not yet been smoke-tested in an actual Minecraft client.

The planned core will define a backend contract rather than expose arbitrary GPU calls throughout the API.

Expected responsibilities include:
- backend initialization and shutdown;
- capability discovery;
- render-thread identity/assertions and task scheduling;
- creation, use, and destruction of supported resources;
- execution of validated pass descriptions;
- diagnostic context for runtime failures.

Do not assume that "backend abstraction" means arbitrary OpenGL/Vulkan/Direct3D switching. The initial goal is to abstract the Minecraft rendering environment actually available to the supported versions. Cross-API portability is a long-term possibility, not an initial requirement.

## 7. Resource lifecycle

GPU resources must have explicit ownership and lifetime classes. The planned model distinguishes imported, transient, persistent, history, and exported resources.

Events that may require invalidation or recreation include:
- resource reload;
- window or framebuffer resize;
- render target dimension/scale change;
- world or client-session transition;
- backend/device recreation;
- pipeline replacement or disposal.

Creation and destruction must occur on the correct render thread. Cleanup must also be safe after partial initialization failures. A stale handle must not be reused after invalidation.

The exact event-to-resource invalidation matrix is a required implementation and testing artifact, not an assumption.

## 8. Graph compilation and optimization

The planned graph compiler will validate resource connections, types, formats, dimensions, dependencies, cycles, stage availability, capabilities, and lifetimes before execution.

Scheduling should be deterministic for the same graph and capability set. It must respect Minecraft stage boundaries and explicit side effects.

Optimization policy:
- semantics-preserving transformations may be enabled when their preconditions are proven;
- approximate quality/performance trade-offs must be explicit and observable;
- unknown custom passes are treated conservatively.

Potential optimizations include dead-pass elimination, redundant-copy elimination, transient allocation reuse, duplicate input acquisition reduction, and carefully constrained pass fusion. None is implemented yet.

## 9. Compatibility policy

Compatibility with Sodium, Iris, and other renderer/shader mods must be tested explicitly. Do not assume that a hook or framebuffer is available or behaves identically under alternate renderers.

Maintain a compatibility matrix containing:
- Minecraft version;
- loader and loader version;
- Shandy version/commit;
- renderer and version;
- shader mod and version;
- GPU and driver where relevant;
- test scenario and result.

## 10. Current implementation status

Implemented:
- `common` descriptor-oriented source/target/effect/pipeline API;
- common runtime lifecycle, capability, backend, render-thread, and frame-scoped target snapshot contracts with unit tests;\n- Fabric and NeoForge hooks that expose the borrowed main world color target synchronously;\n- one-time RenderPearl off-screen clear-pass probes using the common backend resource registry on both loaders (compiled; in-game behavior not yet verified);
- initial validation tests;
- Fabric and NeoForge entrypoints;
- multi-loader Gradle build;
- GitHub Actions build workflow.

Not implemented:
- runtime render hooks;
- executable render backend;
- automatic lifecycle registration of concrete loader backends;
- GPU resource allocation, render-thread dispatch for destroyers, descriptor-aware pooling, and ownership transfer (the common registry provides logical lease/access semantics only);
- GPU resource manager;
- render graph compiler/scheduler;
- actual built-in shader/effect execution;
- entity/block isolation paths;
- profiling and optimization;
- compatibility certification.

The GitHub Actions build passed on 2026-12-13 for commit `284a716995e8ea5bfa8e03762766c617c388d15d`. Later documentation and runtime-contract commits are undergoing CI verification; do not treat the older successful run as validation of the latest `main`. A successful build does not verify in-game rendering behavior.

## 11. Implementation rule

Research the exact Minecraft 26.4 rendering API and loader integration before adding hooks. Prefer the narrowest working path over speculative abstractions. Keep common contracts testable without launching Minecraft, and verify adapter behavior in actual client runs.
