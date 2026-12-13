# Architecture Decision Record Index

This file records durable project decisions so future contributors and AI agents do not repeatedly reopen settled questions without new evidence.

Decision statuses:
- **Accepted** — current project direction.
- **Provisional** — selected for the initial implementation but subject to evidence from the first working integration.
- **Proposed** — not implemented or formally adopted yet.
- **Superseded** — retained for history; no longer current.

## ADR-001 — Keep the common rendering model loader-independent

- Status: Accepted
- Decision: Public common API types must not depend on Fabric- or NeoForge-specific classes.
- Reason: Downstream mods should target one conceptual API, while loader-specific hooks and integration remain in adapter modules.
- Consequence: Some platform differences must be represented as capabilities or adapter diagnostics rather than erased.

## ADR-002 — Use Fabric and NeoForge as initial targets

- Status: Accepted
- Decision: Initial supported loaders are Fabric and NeoForge.
- Reason: Both are important modding environments and the project intends to serve both.
- Consequence: Every runtime feature must be implemented and verified on both loaders before being described as cross-loader support.

## ADR-003 — Do not add Architectury API as a runtime dependency by default

- Status: Accepted
- Decision: Architectury Loom is used for build integration where appropriate, but Architectury API is not automatically a runtime dependency.
- Reason: Build tooling and runtime abstraction are separate concerns. The core should remain as small and independent as possible.
- Consequence: Add runtime dependencies only for concrete capabilities that materially improve the design.

## ADR-004 — The product is a rendering framework, not an effect catalogue

- Status: Accepted
- Decision: The central product is a system for declaring, validating, scheduling, executing, and managing rendering work. Built-in effects are a high-level entry point.
- Reason: High-level effects and shader helpers already exist in the ecosystem; a larger effect count alone is weak differentiation.
- Consequence: Prioritize graph/resource/lifecycle correctness before expanding the built-in effect list.

## ADR-005 — Treat render domains as distinct execution contracts

- Status: Accepted
- Decision: Screen, HUD, World, Entity, Block, Texture, and Custom may share API vocabulary, but they do not automatically share the same render hook or input data.
- Reason: Minecraft's rendering lifecycle and the data available at each stage differ.
- Consequence: Each domain needs explicit stage/input semantics and adapter support reporting.

## ADR-006 — Entity-local effects require an explicit isolation strategy

- Status: Accepted
- Decision: Do not promise that an arbitrary screen-space effect can be applied to an entity by simply passing an entity object.
- Reason: Entity-local compositing can require masks, depth/ID information, a separate render path, or other auxiliary data.
- Consequence: Any entity-targeting API must document how the target is isolated and which effect types are supported.

## ADR-007 — Separate description, validation, compilation, and execution

- Status: Accepted
- Decision: Building a descriptor or graph must not allocate GPU resources or execute rendering work.
- Reason: Pure construction is testable, deterministic, and safe to perform outside the render thread.
- Consequence: Graph compilation produces an execution plan; backend execution happens later under lifecycle and thread constraints.

## ADR-008 — Begin with Minecraft's real rendering environment, not a universal GPU API

- Status: Provisional
- Decision: The first backend abstracts the rendering capabilities actually exposed by the targeted Minecraft version.
- Reason: A generic abstraction designed before a working path risks becoming speculative and leaking unsupported assumptions.
- Consequence: Cross-API portability is not a first-milestone requirement.

## ADR-009 — Optimize conservatively and expose approximation

- Status: Accepted
- Decision: Semantics-preserving transformations and approximate quality changes must be separate categories.
- Reason: Pass fusion, caching, lower-resolution rendering, and temporal reuse can alter results or validity conditions.
- Consequence: Unknown custom passes are conservative by default; approximate behavior must be explicit and diagnosable.

## ADR-010 — Compatibility is a tested matrix, not a blanket claim

- Status: Accepted
- Decision: Do not claim compatibility with Sodium, Iris, or other rendering modifications without testing exact version combinations.
- Reason: Render hooks, framebuffers, and stage ordering can differ across renderer implementations.
- Consequence: Record exact versions, environment, test scenario, and result.

## ADR-011 — Public API sketches are not implemented API

- Status: Accepted
- Decision: Examples in design documents are illustrative unless the implementation and API documentation confirm them.
- Reason: Prevents contributors and downstream users from assuming planned syntax is already available.
- Consequence: Documentation must label current classes separately from future sketches.

## ADR-012 — First runtime milestone is one real pass on both loaders

- Status: Proposed
- Decision: Before building a broad graph compiler, implement and verify one minimal real pass on Fabric and NeoForge.
- Reason: This validates the exact Minecraft API surface, render-thread rules, and adapter boundaries before abstractions expand.
- Consequence: The next engineering task is version-specific API research followed by a minimal execution path.
