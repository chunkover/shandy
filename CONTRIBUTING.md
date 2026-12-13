# Contributing and Agent Guide

This guide is for human contributors and AI coding agents working on Shandy. Read it before proposing architectural changes or implementing rendering behavior.

## 1. Read these documents first

1. `README.md`
2. `docs/PRODUCT_VISION.md`
3. `docs/COMPETITIVE_ANALYSIS.md`
4. `docs/ARCHITECTURE.md`
5. `docs/RENDER_GRAPH_DESIGN.md`
6. `docs/MINECRAFT_26_4_RENDERING_RESEARCH.md`
7. `docs/API_DESIGN.md`
8. `docs/DECISIONS.md`
9. `ROADMAP.md`
10. `docs/LOADER_RUNTIME_INTEGRATION.md`
11. `docs/FULLSCREEN_SHADER_EXAMPLES.md`

These documents intentionally distinguish implemented behavior from proposed design. If documents disagree, inspect the source and tests, then correct the stale document as part of the change. Never turn a future-state design into a claim that the code already supports it.

## 2. Product direction

Shandy is a **shader-agnostic rendering framework**, not simply a shader helper or a large catalogue of visual effects.

The central product direction is to provide a coherent system for:
- declaring rendering work;
- describing typed inputs and outputs;
- validating dependencies and capabilities;
- scheduling work against real Minecraft render stages;
- managing GPU resource ownership and lifecycle;
- executing through Fabric and NeoForge adapters;
- applying only well-defined optimizations;
- exposing diagnostics and profiling to downstream mod developers.

Built-in shader-optional effects are an important entry point, but they are not the entire product. Common use cases should eventually require only high-level Java API calls; advanced integrations must retain an explicit low-level extension path.

## 3. Current reality (2026-12-13)

Implemented in source:
- Gradle multi-module project with `common`, `fabric`, and `neoforge`;
- Minecraft 26.4 / Java 25 target configuration;
- common source/target/effect/ordered-pipeline descriptors and validation tests;
- common backend lifecycle, render-thread executor, capability, resource epoch, resource registry, and lease-aware lifetime contracts;
- immutable shader source maps and generation snapshots;
- Fabric and NeoForge resource-pack ingestion and reload publication;
- loader-neutral GLSL include preprocessing and complete vertex/fragment program preparation;
- per-program shader runtime management, asynchronous pipeline compilation/reload coordination, cache publication, and lease acquisition;
- loader-specific fullscreen output targets, fullscreen-triangle execution, and explicit composition to Minecraft's main color target;
- bundled copy and grayscale shader source examples;
- GitHub Actions build for both loader variants.

Not yet complete or verified:
- high-level effect descriptors are not connected to a renderer and do not execute by themselves;
- built-in effects are not automatically registered or managed by a high-level effect API;
- fullscreen rendering still requires the low-level registration/lease/sampler/callback sequence;
- actual visible output has not been verified in a running Minecraft client;
- render hooks do not cover every overlay, transparency, OIT, entity, or block stage;
- Fabric and NeoForge hook semantics are not assumed to be identical;
- typed render-graph compilation/scheduling, broad render-domain support, profiling, and alternate-renderer compatibility remain future work.

A passing CI build is not an in-game rendering test. State the exact verification performed and keep unverified behavior clearly labeled.

## 4. Rules for AI agents

AI agents must:

1. Read the current source and relevant design documents before editing.
2. Inspect exact Minecraft 26.4 and loader APIs before writing rendering hooks. Do not guess method names or copy old-version examples without checking version applicability.
3. Clearly label proposals, stubs, descriptors, and runtime implementations.
4. Never claim an effect works in-game unless an integration test or reproducible manual test demonstrates it.
5. Keep loader-specific types and hooks inside the corresponding adapter module.
6. Avoid speculative abstractions broader than the first real execution path requires.
7. Update documentation and roadmap checkboxes whenever implementation status changes.
8. Add tests for pure common logic and explain which behavior still requires an actual game client.
9. Treat unknown custom passes as side-effecting and non-optimizable by default.
10. Never enable approximate rendering changes silently.
11. Do not claim superiority over competing frameworks without a reproducible comparison.
12. Preserve existing user work and inspect the branch head before writing.

## 5. Rendering correctness requirements

- Pipeline and graph construction must not allocate GPU resources.
- GPU resource creation and destruction must obey render-thread constraints.
- Resource ownership must be explicit.
- Resource reload, resize, world/session changes, and backend recreation need documented invalidation behavior.
- Entity-local effects must specify how the target is isolated; do not treat them as ordinary screen-space post-processing.
- Render-domain names must correspond to real, documented inputs and execution stages.
- Optimization must preserve the declared semantics or be explicitly classified as approximate.
- Failures must produce actionable diagnostics and must not silently return misleading output.

## 6. Dependency and compatibility discipline

- Keep the common module loader-independent.
- Add dependencies only when there is a concrete need.
- Do not add Architectury API as a runtime dependency merely because Architectury Loom is used for build integration.
- Test Fabric and NeoForge separately.
- Do not assume compatibility with Sodium, Iris, or other rendering modifications.
- Record exact Minecraft, loader, renderer, shader-mod, GPU, and driver versions for compatibility claims.

## 7. Development workflow

- Keep changes focused and reviewable.
- Run relevant unit tests and the full Gradle build.
- If local execution is unavailable, state that clearly and rely on CI only for what it actually tests.
- Update README, roadmap, and design docs when behavior or project direction changes.
- Use commit messages that describe the actual change.
- For commits made during the assisted workflow, include:
  `Co-authored-by: OpenAI Codex <noreply@openai.com>`

## 8. Definition of done

A feature is not done merely because its API compiles. A rendering feature should include, as applicable:

- public API and semantics documented;
- validation and failure behavior defined;
- unit tests for common logic;
- Fabric implementation;
- NeoForge implementation;
- actual in-game verification;
- resize/reload/disposal coverage;
- compatibility notes;
- consumer example;
- roadmap and status updates.

For an early milestone, explicitly state which of these are not yet applicable rather than implying full completion.

## Licensing of Contributions

By submitting a pull request, patch, shader program, documentation update, or
other contribution to Shandy, you agree that your contribution is licensed
under the Apache License, Version 2.0 (see `LICENSE`), without any additional
terms or conditions, as described in Section 5 of the license.

If your contribution includes third-party code, shaders, or assets, state
their original source and license clearly in the pull request description.
