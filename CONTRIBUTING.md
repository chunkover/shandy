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

These documents intentionally distinguish implemented behavior from proposed design. Do not turn a future-state design into a claim that the code already supports it.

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

Built-in shader-optional effects are important, but they are an entry point to the rendering framework rather than the sole differentiator.

## 3. Current reality (2026-12-13)

Implemented:
- Gradle multi-module project with `common`, `fabric`, and `neoforge`;
- Minecraft 26.4 / Java 25 target configuration;
- Fabric and NeoForge entrypoints;
- common source/target/effect/ordered-pipeline descriptor API;
- initial descriptor validation tests;
- GitHub Actions build for loader variants.

Not implemented:
- actual in-game rendering hooks or pass execution;
- backend runtime and capability discovery;
- render-thread executor;
- GPU resource manager;
- typed render graph compiler or scheduler;
- built-in shader execution;
- entity/block isolation and compositing;
- resource invalidation implementation;
- compatibility testing with alternate renderers.

The GitHub Actions build passed on commit `284a716995e8ea5bfa8e03762766c617c388d15d`. That proves the build completed, not that an in-game renderer works.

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
11. Do not claim superiority over Veil, Satin, or VFXWeaver without a reproducible comparison.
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
- Run the relevant unit tests and full Gradle build.
- If local execution is unavailable, state that clearly and rely on CI only for what CI actually tests.
- Update `ROADMAP.md`, README, and design docs when behavior or project direction changes.
- Use commit messages that describe the actual change.
- For commits made during the current assisted workflow, include:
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
