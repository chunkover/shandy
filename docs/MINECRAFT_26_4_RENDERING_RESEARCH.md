# Minecraft 26.4 Rendering API Research

> Research snapshot: 2026-12-13  
> Target: Minecraft 26.4, Java 25, Fabric API 0.169.3+26.4, NeoForge 26.4.x  
> Status: research notes; exact adapter implementation still requires compilation against the pinned artifacts and an in-game smoke test.

This document records version-specific findings. It is intentionally separate from the general architecture because Minecraft's rendering API changes rapidly.

## 1. Executive summary

Minecraft 26.4 is not a safe target for old framebuffer/OpenGL-oriented examples copied from 1.20.x or earlier.

The current rendering direction is based on Blaze3D GPU abstractions, render passes, render state extraction, and frame-graph-oriented execution. Shandy must integrate with this model rather than build a parallel raw-OpenGL renderer.

Key implications:

- Do not make raw OpenGL the core backend contract.
- Treat Minecraft-owned render targets and pass contexts as borrowed resources with a narrow validity window.
- Separate extraction/preparation from drawing/execution.
- Do not assume every render callback allows opening a new render pass.
- Keep Fabric and NeoForge stage adapters distinct, even if they map to common Shandy stage concepts.
- A first proof should use a documented post-level hook or a minimal custom pass whose input/output ownership is fully understood.

## 2. Vanilla 26.4 rendering concepts

The NeoForged 26.3 -> 26.4 migration primer documents the following changes relevant to Shandy:

### 2.1 Texture ownership changed

The previous `AbstractTexture` hierarchy no longer exists. Texture loading now uses `TextureProvider` and `TextureHandle` concepts.

A texture provider separates:
1. preparation of file/resource state;
2. creation of the GPU-backed texture handle;
3. dumping/debug support;
4. release of the created texture resources.

The resulting handle exposes a `GpuTextureView` and `GpuSampler`. Shandy must not assume that a texture is represented by a long-lived mutable framebuffer object.

### 2.2 GPU command and render-pass abstractions

The migration primer documents:
- `RenderPassLayout` for attachment layouts and subpasses;
- `RenderPassDescriptor` for binding concrete attachment views and load/store behavior;
- `CommandEncoder#createRenderPass` for creating a render pass;
- `RenderPass` for binding pipelines/uniforms and issuing draw operations;
- `GpuTextureView` and `GpuFormat` for attachment descriptions.

A render pass may use multiple color/depth attachments and subpasses. Layout attachment order and descriptor attachment order must match.

This is a much better foundation for a future Shandy pass model than a generic framebuffer wrapper, but Shandy should initially wrap only the subset required by the first verified feature.

### 2.3 Dynamic render pipelines

Minecraft 26.4 reworks vanilla `RenderPipeline` construction. Many pipelines are now obtained from dynamic pipeline providers/caches rather than static constants. The migration primer describes `RenderPipelines.dynamicPipeline(parameters, id, factory)`.

Shandy's own graph/pass identity must remain separate from Minecraft's pipeline cache identity. A Shandy pass may select or construct a Minecraft render pipeline through an adapter, but should not expose vanilla's cache key as its public identity.

### 2.4 Render state extraction

Fabric's 26.4 `LevelRenderEvents` documentation explicitly separates extraction events from drawing events:
- prepare the data needed for rendering during extraction;
- draw during the drawing phase;
- attach only the minimum thread-safe data to render states;
- do not attach unsafe objects such as `ClientLevel` to state that may be consumed on another thread.

This confirms that Shandy's render-thread model must not simply equate "client thread" with "GPU execution thread". State extraction and drawing are distinct responsibilities.

## 3. Fabric 26.4 integration findings

Fabric API 0.169.2+26.4 Javadocs document `net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents`. The repository is configured for Fabric API 0.169.3+26.4; before coding, verify that the exact 0.169.3 artifact retains the same signatures and semantics.

### 3.1 Relevant events

- `BEFORE_RENDER_PASS`: called before the main render pass is opened. This is the documented place to open a separate pass that must run before the main pass. Any pass opened here must be closed before the callback returns.
- `START_MAIN`: called at the start of the main pass. The main pass is already open; do not open another render pass here.
- `AFTER_OPAQUE_TERRAIN`: called after opaque terrain and before solid feature geometry.
- `AFTER_SOLID_FEATURES`: called after solid entity/block-entity/particle submits.
- `BEFORE_TRANSLUCENT_TERRAIN`: after opaque terrain/features/overlays/gizmos and before translucent terrain/particles.
- `AFTER_TRANSLUCENT_TERRAIN`: after translucent terrain and before translucent particles.
- `END_MAIN`: called inside the main render pass before it closes.
- `AFTER_RENDER_PASS`: called after the main render pass has closed. The Javadocs explicitly identify this as the place to open a separate pass immediately after the main pass, for example to read/post-process what it drew. Any opened pass must be closed before returning.
- `COLLECT_SUBMITS`: adds custom submit nodes before submit geometry is drawn; this is for custom geometry submission, not a generic post-processing hook.

### 3.2 First candidate hook

For a post-level proof-of-life, `AFTER_RENDER_PASS` is the most promising documented candidate because it runs after the main render pass has closed and explicitly permits opening a separate pass.

This does **not** yet prove that the main scene color is exposed as a sampleable texture at that point, nor that every alternate renderer preserves the event's assumptions. The exact context type, target view, synchronization, and output path must be inspected in the pinned API source and verified in-game.

Do not select a hook based only on its name. Its pass-open/close rules and available attachments determine whether it is usable.

## 4. NeoForge 26.4 integration findings

The NeoForge 26.4 branch is changing quickly. Do not copy a 26.3 Javadoc example as proof of a 26.4 API signature.

The current 26.4 migration primer confirms the vanilla rendering changes (GPU texture handles, render-pass layouts, command encoders, dynamic pipelines), but it is not a loader-specific event reference.

Before implementing the NeoForge adapter, inspect the exact 26.4.x source/artifact for:
- current `RenderLevelStageEvent` classes and stage ordering;
- whether an event exposes an active `RenderPass`, a frame-graph builder, or another constrained context;
- whether a new render pass is permitted at the selected stage;
- how custom render state must be extracted and carried to drawing;
- the exact NeoForge client event bus and registration requirements.

Older NeoForge `RenderLevelStageEvent` Javadocs from 26.3 and earlier are not authoritative for 26.4. The API has undergone significant rendering changes.

## 5. Render graph relationship

Minecraft's internal frame graph and Shandy's declarative graph are related but not interchangeable.

Shandy's graph should express mod-author intent and validate:
- logical resource identity and versions;
- pass input/output types;
- dimensions, formats, sample counts, and usage;
- dependencies and cycles;
- render-domain/stage availability;
- resource ownership and lifetime.

The platform adapter then translates the supported part of a compiled Shandy plan into Minecraft 26.4 frame-graph/pass operations.

Do not expose Minecraft's internal `FrameGraphBuilder` directly as the public cross-loader API. It is a platform implementation detail and loader integration may expose different insertion points.

At the same time, do not reimplement GPU synchronization or attachment lifetime if Minecraft's frame graph already owns those responsibilities. Shandy should delegate to vanilla where possible.

## 6. Recommended first runtime milestone

The first milestone should be deliberately narrow:

1. Register one verified world-render callback on Fabric.
2. Register the equivalent verified callback on NeoForge.
3. Obtain one documented, valid render input or create a Shandy-owned offscreen target.
4. Execute one minimal pass through Blaze3D GPU abstractions.
5. Produce a visible but harmless output (for example, a simple overlay/diagnostic quad) without changing world state.
6. Ensure all pass/resource objects are closed or released according to the API contract.
7. Verify the same behavior on both loaders in an actual client.
8. Test reload, resize, and clean shutdown.

If the chosen callback cannot legally create a pass or access a valid input target, choose another stage rather than bypassing the renderer with raw OpenGL or brittle injections.

## 7. Research sources

- Fabric: [Fabric for Minecraft 26.4](https://fabricmc.net/2026/12/08/264.html)
- Fabric API 0.169.2+26.4 Javadocs: [LevelRenderEvents](https://maven.fabricmc.net/docs/fabric-api-0.169.2%2B26.4/net/fabricmc/fabric/api/client/rendering/v1/level/LevelRenderEvents.html)
- Fabric API releases: [Fabric API releases](https://github.com/FabricMC/fabric-api/releases)
- NeoForged: [Minecraft 26.3 -> 26.4 Mod Migration Primer](https://github.com/neoforged/.github/blob/main/primers/26.4/index.md)
- Fabric rendering concepts: [Basic Rendering Concepts](https://docs.fabricmc.net/develop/rendering/basic-concepts)

The Fabric rendering guide currently identifies itself as 26.3 in its version navigation, so it is useful for broad concepts only; prefer 26.4 Javadocs and the 26.4 migration primer for version-specific API details.

## 8. Open questions before implementation

- What exact scene color/depth views are available at the selected stage on each loader?
- Does NeoForge 26.4 expose the required post-main-pass insertion point directly?
- Does the target render stage execute once or multiple times under improved transparency/OIT?
- What resource is owned by Minecraft, and what must Shandy allocate itself?
- What are the exact render-thread and command-submission guarantees?
- Can the chosen proof be expressed through vanilla's frame graph instead of an independently submitted pass?
- Which renderer modifications preserve the relevant event contract?

These questions must be answered from the pinned source and a working client before the adapter is marked implemented.
