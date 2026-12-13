# Minecraft 26.4 Rendering API Research

> Research snapshot: 2026-12-13  
> Target: Minecraft 26.4, Java 25, Fabric API 0.169.3+26.4, NeoForge 26.4.x  
> Status: research notes; exact adapter implementation still requires compilation against the pinned artifacts and an in-game smoke test.

This document records version-specific findings. It is intentionally separate from the general architecture because Minecraft's rendering API changes rapidly.

## 1. Executive summary

Minecraft 26.4 is not a safe target for old framebuffer/OpenGL-oriented examples copied from 1.20.x or earlier.

The current rendering direction is based on the RenderPearl GPU API, render passes, render state extraction, and frame-graph-oriented execution. The public GPU contracts have moved under `com.mojang.renderpearl.api`; do not assume the older `com.mojang.blaze3d.systems` package layout. Shandy must integrate with this model rather than build a parallel raw-OpenGL renderer.

Key implications:

- Do not make raw OpenGL the core backend contract. Minecraft 26.4 can run with Vulkan as the default graphics API, and Fabric's event Javadoc wording about OpenGL calls must not be interpreted as permission to build the framework around GL-only calls.
- Use the public RenderPearl API (`com.mojang.renderpearl.api`) for GPU commands and resources where supported.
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

The migration primer documents the 26.4 RenderPearl/Blaze3D-facing concepts:
- `RenderPassLayout` for attachment layouts and subpasses;
- `RenderPassDescriptor` for binding concrete attachment views and load/store behavior;
- `CommandEncoder#createRenderPass` for creating a render pass;
- `RenderPass` for binding pipelines/uniforms and issuing draw operations;
- `GpuTextureView` and `GpuFormat` for attachment descriptions.

The package naming has changed during the 26.x rendering transition. In 26.4 the public GPU interfaces are under `com.mojang.renderpearl.api` (for example `com.mojang.renderpearl.api.commands.RenderPass` and related device/texture interfaces), while frame-graph builder/resource classes remain under `com.mojang.blaze3d.framegraph` / `com.mojang.blaze3d.resource`. Always follow the exact 26.4 dependency source instead of importing package names from 26.3 or earlier examples.

A render pass may use multiple color/depth attachments and subpasses. Layout attachment order and descriptor attachment order must match.

This is a much better foundation for a future Shandy pass model than a generic framebuffer wrapper, but Shandy should initially wrap only the subset required by the first verified feature. Note that the NeoForge stage-event API uses the separate `com.mojang.renderpearl.api.commands.RenderPass` type for active stage passes; do not conflate it with Blaze3D's command-encoder/render-pass APIs described by the migration primer.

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

The exact NeoForge `26.4.x` branch source was inspected on 2026-12-13. This resolves several previously open questions.

### 4.1 `FrameGraphSetupEvent`

NeoForge provides `net.neoforged.neoforge.client.event.FrameGraphSetupEvent`.

Its source documents that it fires at the start of level rendering, immediately before vanilla frame passes are set up. It exposes:
- `getFrameGrapBuilder()` (note the current source spelling, including the missing second 'h' in "Graph");
- `getTargetBundle()` returning the level render target bundle;
- frustum;
- camera render state;
- model-view matrix;
- profiler.

The event is non-cancellable and fires on the main NeoForge event bus, only on the logical client.

This is a strong integration point for Shandy's graph adapter: it allows Shandy to append work to the same Minecraft frame graph instead of creating an unrelated graph and submitting it separately. The adapter must still respect vanilla resource handles, pass dependencies, and target-bundle semantics.

### 4.2 `RenderLevelStageEvent`

The exact 26.4.x source imports its active stage pass as `com.mojang.renderpearl.api.commands.RenderPass` and defines:
- `AfterSky`;
- `AfterOpaqueBlocks`;
- `AfterOpaqueFeatures`;
- `AfterTranslucentFeatures`;
- `AfterTranslucentBlocks`;
- `AfterTranslucentParticles`;
- `AfterWeather`;
- `OitTranslucent`;
- `AfterLevel`.

All stages except `AfterSky` and `AfterLevel` provide an active `com.mojang.renderpearl.api.commands.RenderPass`. The event explicitly requires handlers to use that active pass rather than creating another one, and the returned pass must not be closed by the subscriber.

Buffer uploads and buffer resizes for stages with an active pass must be performed in `PrepareRenderBuffersEvent`. Custom geometry submission belongs in `SubmitCustomGeometryEvent`.

The event order differs depending on whether improved transparency is enabled:
- classic path: opaque blocks/features, translucent features/blocks/particles, weather, then level completion;
- improved transparency path: an `OitTranslucent` event is emitted for each OIT stage.

Therefore, Shandy must not assume a single callback invocation per world frame. Stage identity must include OIT-stage context when applicable, or reject unsupported repeated-stage semantics.

### 4.3 Adapter consequence

For NeoForge 26.4, the preferred model is:
1. use `FrameGraphSetupEvent` to declare graph work and dependencies before vanilla passes are added;
2. use stage events only when a feature specifically needs a stage-local active RenderPass;
3. never close a borrowed active RenderPass;
4. do not upload/resize GPU buffers from stage callbacks when the source contract requires `PrepareRenderBuffersEvent`;
5. use the dedicated submit event for custom geometry.

### 4.4 Source of truth

The implementation was inspected directly in the NeoForge `26.4.x` branch:
- [RenderLevelStageEvent.java](https://raw.githubusercontent.com/neoforged/NeoForge/26.4.x/src/client/java/net/neoforged/neoforge/client/event/RenderLevelStageEvent.java)
- [FrameGraphSetupEvent.java](https://raw.githubusercontent.com/neoforged/NeoForge/26.4.x/src/client/java/net/neoforged/neoforge/client/event/FrameGraphSetupEvent.java)

These source files, rather than older 26.3 Javadocs, are authoritative for the current branch. Recheck them when updating NeoForge versions.

## 5. Minecraft frame-graph integration

Minecraft's frame graph is a first-class execution system, not just an internal implementation detail to ignore.

The 26.4 NeoForge integration exposes the live `FrameGraphBuilder` through `FrameGraphSetupEvent`, before vanilla level passes are declared. Vanilla's frame graph model includes:
- `FrameGraphBuilder.addPass(name)`;
- `importExternal(name, resource)` for resources owned outside the current graph;
- `createInternal(name, descriptor)` for graph-scoped resources;
- pass declarations such as `reads`, `readsAndWrites`, `requires`, and `executes`;
- graph execution and resource lifetime assignment.

Shandy should not duplicate the platform graph's scheduling and lifetime machinery where it can safely delegate to it. Shandy still needs its own loader-independent logical graph for validation, diagnostics, and cross-loader semantics, then translate the supported compiled plan into the live Minecraft graph.

The exact Fabric API `0.169.3+26.4` source was inspected from its release tag. Its `LevelRenderEvents` contract matches the 0.169.2 Javadocs used above, including the `AFTER_RENDER_PASS` semantics. Fabric's event contexts expose `GameRenderer`, `LevelRenderer`, and `LevelRenderState`; the post-pass context is a `LevelTerrainRenderContext` and does not expose a `RenderPass`. The in-pass context is `LevelRenderPassRenderContext`, which exposes the active `com.mojang.renderpearl.api.commands.RenderPass`. `LevelTranslucentRenderContext` extends it and exposes the current nullable `OitStage`. The event API does not expose the same `FrameGraphBuilder` insertion event as NeoForge's `FrameGraphSetupEvent`.

This is a meaningful adapter asymmetry. Fabric's documented `AFTER_RENDER_PASS` hook permits opening a separate pass after the main pass closes, while NeoForge exposes a pre-vanilla graph setup hook. Do not pretend both adapters have identical insertion mechanics. The common Shandy graph should remain loader-independent, but adapter compilation/execution may differ.

## 6. Render graph relationship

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

## 7. Recommended first runtime milestone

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

## 8. Research sources

- Fabric: [Fabric for Minecraft 26.4](https://fabricmc.net/2026/12/08/264.html)
- Fabric API 0.169.2+26.4 Javadocs: [LevelRenderEvents](https://maven.fabricmc.net/docs/fabric-api-0.169.2%2B26.4/net/fabricmc/fabric/api/client/rendering/v1/level/LevelRenderEvents.html)
- Exact Fabric API 0.169.3+26.4 source: [LevelRenderEvents.java](https://raw.githubusercontent.com/FabricMC/fabric-api/0.169.3%2B26.4/fabric-rendering-v1/src/client/java/net/fabricmc/fabric/api/client/rendering/v1/level/LevelRenderEvents.java)
- Exact Fabric API 0.169.3+26.4 source: [AbstractLevelRenderContext.java](https://raw.githubusercontent.com/FabricMC/fabric-api/0.169.3%2B26.4/fabric-rendering-v1/src/client/java/net/fabricmc/fabric/api/client/rendering/v1/level/AbstractLevelRenderContext.java)
- Exact Fabric API 0.169.3+26.4 source: [LevelTerrainRenderContext.java](https://raw.githubusercontent.com/FabricMC/fabric-api/0.169.3%2B26.4/fabric-rendering-v1/src/client/java/net/fabricmc/fabric/api/client/rendering/v1/level/LevelTerrainRenderContext.java)
- Exact Fabric API 0.169.3+26.4 source: [LevelRenderPassRenderContext.java](https://raw.githubusercontent.com/FabricMC/fabric-api/0.169.3%2B26.4/fabric-rendering-v1/src/client/java/net/fabricmc/fabric/api/client/rendering/v1/level/LevelRenderPassRenderContext.java)
- Exact Fabric API 0.169.3+26.4 source: [LevelTranslucentRenderContext.java](https://raw.githubusercontent.com/FabricMC/fabric-api/0.169.3%2B26.4/fabric-rendering-v1/src/client/java/net/fabricmc/fabric/api/client/rendering/v1/level/LevelTranslucentRenderContext.java)
- Fabric API releases: [Fabric API releases](https://github.com/FabricMC/fabric-api/releases)
- NeoForged: [Minecraft 26.3 -> 26.4 Mod Migration Primer](https://github.com/neoforged/.github/blob/main/primers/26.4/index.md)
- Fabric rendering concepts: [Basic Rendering Concepts](https://docs.fabricmc.net/develop/rendering/basic-concepts)

The Fabric rendering guide currently identifies itself as 26.3 in its version navigation, so it is useful for broad concepts only; prefer 26.4 Javadocs and the 26.4 migration primer for version-specific API details.

## 9. Open questions before implementation

- What exact scene color/depth views are available at the selected stage on each loader?
- What RenderPearl public API methods are present in the exact Minecraft 26.4 artifact, and which are supported by both OpenGL and Vulkan backends?
- Which exact Fabric callback/target access path is the safest equivalent to NeoForge's graph insertion path?
- Does the target render stage execute once or multiple times under improved transparency/OIT?
- What resource is owned by Minecraft, and what must Shandy allocate itself?
- What are the exact render-thread and command-submission guarantees?
- Can the first proof be expressed through vanilla's frame graph on both loaders, or must the Fabric adapter use a constrained post-pass path?
- Which renderer modifications preserve the relevant event contract?

These questions must be answered from the pinned source and a working client before the adapter is marked implemented.


## 10. RenderPearl API surface inspected for the first shader pass

A decompilation of the Minecraft 26.4-rc-1 client was inspected on 2026-12-13 to establish the actual public API shape. This is a source-level research aid, **not** a substitute for compiling against Shandy's exact pinned Minecraft artifact. Reconcile signatures against that artifact before implementation.

### 10.1 Command encoder operations

The inspected `com.mojang.renderpearl.api.commands.CommandEncoder` exposes:

- `createRenderPass(RenderPassDescriptor)`;
- `clearColorTexture`, `clearColorAndDepthTextures`, `clearDepthTexture`, and `clearStencilTexture`;
- `writeToTexture`;
- `copyBufferToTexture`;
- `copyTextureToBuffer`;
- `copyTextureToTexture`;
- `createFence`;
- `submit()`.

There is no encoder `close()` method in this interface. A command encoder is submitted explicitly. Render passes are closeable and must be closed before submission.

The texture copy method takes a source texture, destination texture, mip level, destination offset, source offset, and extent. This makes a copy-based intermediate path technically possible, but it does **not** prove that an imported Minecraft target has copy-source usage, compatible format/sample count, or a safe lifetime at every loader callback. Do not add a main-target copy until those conditions are checked at runtime and in the pinned API.

### 10.2 Texture usage flags

The inspected `GpuTexture` declares:
- `USAGE_COPY_DST`;
- `USAGE_COPY_SRC`;
- `USAGE_TEXTURE_BINDING`;
- `USAGE_RENDER_ATTACHMENT`;
- `USAGE_CUBEMAP_COMPATIBLE`.

A Shandy-owned intermediate texture intended for both sampling and render attachment must request the corresponding usage flags at creation. Copy usage must be requested explicitly when using copy commands. Do not infer usage from the fact that a `GpuTextureView` exists.

### 10.3 Render pass attachment contract

`RenderPassDescriptor` is built with a `RenderPassLayout` and ordered attachments. The builder validates attachment count, format equality against the layout, and matching view dimensions. Each attachment records load/store behavior and an optional clear value.

The default `CommandEncoder#createRenderPass(label, layout, colorView, clearColor)` overload builds a descriptor and a render area matching the color view. For multi-attachment passes, construct the descriptor explicitly so load/store and depth semantics remain visible in Shandy's adapter.

### 10.4 Shader pipeline path

The inspected client exposes the following division:

1. `com.mojang.blaze3d.pipeline.RenderPipeline` describes shader identifiers, bind-group layouts, color target state, vertex format, topology, culling, depth/stencil state, and push-constant size.
2. `ShaderSource` supplies shader text and include contents.
3. `GlslCompiler.compileToSpv(...)` compiles GLSL to SPIR-V using device information and shader defines.
4. `GpuDevice.createSpvModule(...)` creates a RenderPearl shader module.
5. `CompiledRenderPipeline.CreateInfo` carries shader modules, vertex bindings/attributes, uniforms, attachment subpass, and pipeline state.
6. `GpuDevice.compilePipeline(createInfo)` returns a pending compiled pipeline.
7. `RenderPass.setPipeline(...)`, `setUniform(...)`, vertex/index buffer binding, and draw methods execute the pipeline inside a compatible pass.

Minecraft also has `PipelineBuilder` and `PipelineCache`, which compile a vanilla `RenderPipeline` against a `ShaderSource` and a specific `RenderPassLayout.Subpass`. Shandy should investigate reuse of this supported path before implementing its own shader compiler/cache. The common Shandy API should not expose these Minecraft-specific types.

### 10.5 Fullscreen pass constraints

A visible post-process pass needs more than a shader file. Before implementation, the adapter must settle:
- the source target's actual usage flags, format, dimensions, and sample count;
- whether the source can be sampled in the selected callback;
- a separate output attachment (never sample and render to the same texture in one pass);
- a pipeline compiled for the exact output attachment layout/subpass;
- a valid vertex-input strategy (or a verified vertex-buffer-free path);
- sampler and uniform binding declarations matching shader reflection;
- load/store behavior that preserves the destination when required;
- resource lifetime through command submission and GPU completion.

The next implementation should first produce a loader-local, Shandy-owned off-screen fullscreen pass. Only after that passes runtime validation should Shandy attempt to composite into a borrowed Minecraft main target. This avoids risking the game's primary color buffer while shader compilation, binding, and draw semantics are still being proven.

### 10.6 Reference source

The source-level inspection used the public decompilation repository:
- [Minecraft 26.4-rc-1 client decompilation](https://github.com/havaianasdestruido/MC-Client-26.4-rc-1)
- [CommandEncoder.java](https://github.com/havaianasdestruido/MC-Client-26.4-rc-1/blob/main/sources/com/mojang/renderpearl/api/commands/CommandEncoder.java)
- [GpuDevice.java](https://github.com/havaianasdestruido/MC-Client-26.4-rc-1/blob/main/sources/com/mojang/renderpearl/api/device/GpuDevice.java)
- [CompiledRenderPipeline.java](https://github.com/havaianasdestruido/MC-Client-26.4-rc-1/blob/main/sources/com/mojang/renderpearl/api/pipeline/CompiledRenderPipeline.java)
- [RenderPassDescriptor.java](https://github.com/havaianasdestruido/MC-Client-26.4-rc-1/blob/main/sources/com/mojang/renderpearl/api/commands/RenderPassDescriptor.java)
- [RenderPipeline.java](https://github.com/havaianasdestruido/MC-Client-26.4-rc-1/blob/main/sources/com/mojang/blaze3d/pipeline/RenderPipeline.java)
- [PipelineBuilder.java](https://github.com/havaianasdestruido/MC-Client-26.4-rc-1/blob/main/sources/com/mojang/blaze3d/pipeline/PipelineBuilder.java)

Because this is an RC decompilation mirror, verify every method against the resolved stable 26.4 dependency and the exact NeoForge/Fabric runtime before relying on it.

## 11. PipelineBuilder contract and fullscreen-pass implementation notes

The same pinned 26.4-rc-1 source mirror was inspected for the frontend pipeline builder. The following signatures and behaviors are visible in the decompiled source; they must still be checked against the resolved Gradle artifact before code relies on them.

### 11.1 PipelineBuilder

`com.mojang.blaze3d.pipeline.PipelineBuilder` is constructed with a `GpuDevice` and owns a `GlslCompiler`. It is `AutoCloseable` through Minecraft's unchecked closeable interface.

Relevant methods:

- `compilePipeline(RenderPipeline, RenderPassLayout.Subpass, ShaderSource)` returns `CompiledRenderPipeline.Pending`;
- an overload accepts an `Executor` and returns `CompletableFuture<CompiledRenderPipeline.Pending>`;
- compilation resolves each shader identifier through `ShaderSource.getShader(id, type)`;
- GLSL is compiled to SPIR-V using the device's `DeviceInfo`;
- shader modules are reflected to infer vertex inputs and descriptor bindings;
- each reflected descriptor must have a matching `BindGroupLayout.UniformDescription`, otherwise compilation fails;
- `GpuDevice.compilePipeline(CreateInfo)` returns the pending backend pipeline;
- temporary SPIR-V modules are closed after the backend compile request is created.

This strongly favors reusing Minecraft's `PipelineBuilder` rather than creating a second Shandy GLSL compiler. Shandy should own lifecycle, cache keys, diagnostics, and adapter policy, while delegating compilation to the supported Minecraft frontend.

### 11.2 RenderPipeline builder requirements

The inspected `com.mojang.blaze3d.pipeline.RenderPipeline.Builder` supports:
- `withLocation`;
- `withVertexShader` and `withFragmentShader`;
- `withBindGroupLayout`;
- `withColorTargetState`;
- `withVertexBinding`;
- `withPrimitiveTopology`;
- optional depth/stencil, culling, polygon mode, defines, and push constants.

Its `build()` requires a location, vertex shader, fragment shader, and primitive topology. Therefore a fullscreen pass cannot be constructed by supplying only a fragment shader. The vertex shader and topology must be explicit even if the intended geometry is a fullscreen triangle.

### 11.3 RenderPass API

The inspected `RenderPass` exposes:
- `setPipeline(CompiledRenderPipeline)`;
- texture/sampler and buffer `setUniform` overloads;
- `setViewport`;
- `setVertexBuffer` and `setIndexBuffer`;
- `draw` / `drawIndexed`;
- `nextSubpass`.

A fullscreen-triangle path may avoid a vertex buffer only if the vertex shader derives positions from `gl_VertexIndex` and the backend accepts a zero-vertex-buffer pipeline. This must be verified against the exact compiled pipeline validation and both OpenGL/Vulkan implementations before choosing it. Otherwise use a small Shandy-owned immutable vertex buffer and manage it with the same epoch/lifetime rules as other GPU resources.

### 11.4 Uniform layout and source sampling

`PipelineBuilder` reflects shader descriptors and requires each descriptor name to exist in a `BindGroupLayout`. This means the fullscreen source sampler must be declared in both GLSL and the pipeline's bind-group layout using the exact descriptor name and resource type. Do not guess the enum values or layout constructors: inspect the pinned `BindGroupLayout`, `UniformDescription`, `UniformType`, and `GpuSampler` signatures from the actual resolved artifact first.

### 11.5 Implementation sequence (no visible-output claim yet)

The first visible-effect implementation should be staged as follows:

1. Add a loader-local shader source backed by Shandy's own namespaced resources; it must resolve vertex, fragment, and include requests and have a clear close/reload lifecycle.
2. Build a tiny test pipeline with an explicit vertex shader and fragment shader that samples one Shandy-owned input texture and writes to a separate Shandy-owned RGBA8 output.
3. Compile through Minecraft's `PipelineBuilder` for the exact `RenderPassLayout.Subpass`; finish the pending pipeline on the render thread according to the actual device contract.
4. Bind the source texture and sampler with a matching reflected uniform layout.
5. Draw a fullscreen triangle or a small owned vertex buffer into the off-screen output.
6. Keep the compiled pipeline, shader source, sampler, buffers, views, and textures in an epoch-bound resource owner; invalidate and recreate them on device/resource reload and size changes.
7. Add a deterministic readback or in-game visual smoke test. Do not report a visible effect as working based only on successful compilation.
8. Only after the off-screen result is verified, add a separately validated composite stage to the borrowed Minecraft target. Never sample from and render to the same texture in one pass.

The current implementation remains a clear-only probe. None of the shader compilation, sampling, fullscreen geometry, or visible compositing steps above should be marked complete until implemented and tested.


## 12. ShaderSource bridge details and include ownership

A further inspection of the 26.4-rc-1 decompilation clarified the native shader-source contract:

- com.mojang.blaze3d.pipeline.ShaderSource is an AutoCloseable interface.
- Its shader lookup is getShader(Identifier id, ShaderType type), returning nullable source text.
- Its include lookup is getInclude(Identifier id), returning ShaderSource.CachedIncludeSource.
- CachedIncludeSource.create(Identifier id, String source) allocates a native shaderc_include_result; each returned cached include object must eventually be closed to free its native allocations.
- Vanilla ShaderManager.Configs stores shader text keyed by (Identifier, ShaderType) and cached include objects keyed by Identifier; its close() closes every cached include object.
- Vanilla shader files are discovered below shaders; include files use shaders/include/ and the .glsl extension. Shader stage extensions are provided by ShaderType.

A Shandy adapter must not create a fresh CachedIncludeSource on every include lookup and lose track of it. It should own a cache for the full lifetime of one immutable source snapshot, return stable cached include objects, and close them exactly once when that snapshot is retired. A reload should build a replacement snapshot, atomically publish it at a safe boundary, and defer closing the old snapshot until no in-flight compilation can still use it.

The common ShaderSourceMap added in this milestone stores only immutable Java strings and does not allocate or own native include objects. The platform bridge that implements Minecraft's ShaderSource remains pending until the stable 26.4 resolved artifact signatures and reload/compilation concurrency contract are verified.

**Important version caveat:** these method names and Identifier types were read from the 26.4-rc-1 decompilation mirror. Do not replace them with older ResourceLocation examples, but still reconcile the signatures against the exact stable artifact resolved by this repository before implementing the bridge.



## 13. ShaderSource API verification gate (2026-12-13)

The shader-source bridge is intentionally **not implemented yet**. The available evidence is split across version boundaries, and those boundaries matter:

- The 26.3 Javadocs expose `com.mojang.renderpearl.api.pipeline.ShaderSource`, with `getShader(Identifier, ShaderType)` and `getInclude(Identifier)`.
- The 26.3 Javadocs describe `ShaderSource.CachedIncludeSource` as an `AutoCloseable` record with `create(Identifier, String)`, `createError(String)`, and `close()`.
- The 26.3 Javadocs expose `com.mojang.renderpearl.frontend.shaders.PipelineBuilder`, whose `compilePipeline(RenderPipeline, ShaderSource, Executor)` returns `CompletableFuture<CompiledRenderPipeline.Pending>`.
- The existing 26.4-rc-1 decompilation notes in section 12 describe a different-looking bridge shape under `com.mojang.blaze3d.pipeline`. That RC mirror is not the pinned stable artifact and must not be treated as proof of the stable package/signatures.
- The 26.4 stable Javadoc package overview indicates RenderPearl packages are present, but the individual class pages could not be retrieved during this verification pass. The exact Gradle-resolved Minecraft/NeoForge artifact has not yet been inspected directly.

Therefore, none of those method signatures should be copied into production code until the resolved 26.4 artifact used by the current Gradle build has been inspected. In particular, do not resolve the apparent package/API discrepancy by assuming that 26.3 Javadocs or the 26.4-rc-1 mirror are authoritative.

### Native include ownership findings and constraints

The 26.3 Javadocs establish that a cached include result is closeable, but do not by themselves establish the lifetime/ownership contract of objects returned from `ShaderSource.getInclude`. The 26.4-rc-1 vanilla decompilation notes indicate that vanilla caches include-result objects and closes the cache as a group. This is useful evidence for a design, but still needs stable-artifact confirmation.

The safe implementation constraints are:

1. Never allocate a native include-result object on every lookup without retaining ownership of it.
2. Never share one closeable include-result object across unrelated owners or generations unless the stable API explicitly documents that sharing.
3. Keep a generation-local include cache if native include objects are needed.
4. Close every generation-owned native object exactly once, only after all compilation tasks using that generation have completed.
5. Hold a `ShaderSourceRepository.SnapshotLease` until the entire asynchronous compilation future completes, including exceptional completion or cancellation. If the compile method throws before returning a future, release the lease synchronously.
6. Do not close a compiler/builder while its compilation tasks are still using it; builder lifetime must be managed separately from source-generation lifetime.

The repository lease primitive already supplies the source-generation lifetime mechanism. The missing part is a bridge whose exact native types and ownership semantics are verified against the pinned stable artifact.

### Shandy preprocessor versus native ShaderC includes

Shandy's common `GlslIncludePreprocessor` currently accepts the explicit Shandy syntax `#include "namespace:path"` and expands it to plain GLSL before compilation. This is a loader-neutral source transformation and is distinct from Minecraft ShaderC's native include callback contract.

The intended first integration should preprocess each shader against one captured immutable source snapshot, then compile the expanded vertex/fragment text. It should not accidentally send Shandy's `namespace:path` include syntax to ShaderC as though it were a vanilla include identifier. If the stable Minecraft pipeline builder only accepts shader identifiers and a `ShaderSource` resolver (rather than direct source strings), the bridge must expose the preprocessed stage text under stable synthetic identifiers and resolve those identifiers from the captured snapshot. The exact implementation depends on the stable method signatures.

Native `getInclude` support should be implemented only if the stable compiler path actually requires it after preprocessing, or if Shandy deliberately supports a second, explicitly documented native-include mode. Do not silently mix the two include syntaxes.

### Required verification before implementation

- [ ] Inspect the exact Minecraft 26.4 artifact resolved by the Fabric build and record the fully qualified `ShaderSource`, `CachedIncludeSource`, `PipelineBuilder`, `RenderPipeline`, and `CompiledRenderPipeline` signatures.
- [ ] Inspect the exact Minecraft artifact resolved by NeoForge 26.4.0.0-beta and compare the API surface; do not assume both loaders resolve identical artifacts.
- [ ] Inspect bytecode/source for include-result allocation, cache ownership, and close behavior.
- [ ] Confirm whether `PipelineBuilder.compilePipeline` retains the source provider after its returned future completes, or whether the future is the full source-access boundary.
- [ ] Confirm how pending pipelines are finalized and which thread owns that operation.
- [ ] Add adapter-level compile tests or a minimal client smoke test before marking the bridge implemented.

References used for this verification pass:

- 26.3 `ShaderSource.CachedIncludeSource` Javadocs: https://aldak0.ru/javadoc/26.3.x/com/mojang/renderpearl/api/pipeline/ShaderSource.CachedIncludeSource.html
- 26.3 `PipelineBuilder` Javadocs: https://aldak0.ru/javadoc/26.3.x/com/mojang/renderpearl/frontend/shaders/PipelineBuilder.html
- 26.3 `GlslCompiler` Javadocs: https://aldak0.ru/javadoc/26.3.x/com/mojang/renderpearl/frontend/shaders/GlslCompiler.html
- Minecraft 26.4 stable release notes: https://feedback.minecraft.net/hc/en-us/articles/51002078163085-Minecraft-Java-Edition-26-4


## 14. Stable 26.4 shader API compile-time verification (2026-12-13)

The repository now contains loader-local compile-time compatibility probes:

- `fabric/src/main/java/dev/chunkover/shandy/fabric/MinecraftShaderApi.java`
- `neoforge/src/main/java/dev/chunkover/shandy/neoforge/MinecraftShaderApi.java`

Both probes compile against their respective Gradle-resolved loader dependencies and reference the following exact API surface:

- `com.mojang.blaze3d.pipeline.ShaderSource`;
- `ShaderSource#getShader(Identifier, ShaderType)`;
- `ShaderSource#getInclude(Identifier)`, returning `ShaderSource.CachedIncludeSource`;
- `com.mojang.blaze3d.pipeline.PipelineBuilder`;
- `PipelineBuilder#compilePipeline(RenderPipeline, RenderPassLayout.Subpass, ShaderSource)`, returning `CompiledRenderPipeline.Pending`;
- `com.mojang.blaze3d.pipeline.RenderPipeline`;
- `com.mojang.renderpearl.api.pipeline.RenderPassLayout`;
- `com.mojang.renderpearl.api.pipeline.ShaderType`.

This resolves the earlier package/signature uncertainty for the methods above at Java compile time for both configured loader variants. GitHub Actions Build succeeded for both probe commits:
- Fabric probe: `6d9ca13042aa7287aa8251746453f0a5a38f8c25`;
- NeoForge probe: `746e4666c9dfed5872284e095d45578292635a91`.

**Scope limitation:** these probes intentionally do not instantiate a GPU device, allocate a native include result, invoke compilation, or exercise resource reload. They prove that the relevant classes and method signatures exist in each resolved compile classpath; they do not prove runtime behavior, ownership semantics, thread requirements, or that the pending pipeline is finalized correctly. The native include cache and async compilation lifetime gates in section 13 remain in force. Next, implement a generation-owned platform ShaderSource bridge and test its lifecycle independently before invoking PipelineBuilder.

The earlier 26.4-rc-1 source inspection remains useful for understanding likely ownership behavior, but compile-time signature verification does not turn RC-only implementation details into stable runtime guarantees.


## 15. Loader-local native ShaderSource adapters (2026-12-13)

Both loader modules now contain a concrete adapter from a fully preprocessed common Shandy program to Minecraft's native `ShaderSource`:

- `fabric/src/main/java/dev/chunkover/shandy/fabric/MinecraftShaderSource.java`
- `neoforge/src/main/java/dev/chunkover/shandy/neoforge/MinecraftShaderSource.java`

The adapter:

1. derives stable synthetic vertex and fragment shader identifiers below `shaders/shandy/preprocessed/`;
2. serves the already-expanded stage strings through `getShader`;
3. deliberately does not forward Shandy's `namespace:path` include syntax to native ShaderC;
4. returns a cached native error include result for unexpected native include requests, making a missing preprocessing step fail explicitly;
5. owns every native `CachedIncludeSource` it creates and closes each one exactly once when the adapter closes;
6. rejects access after close and synchronizes lookup/close so an include result cannot be allocated concurrently with disposal.

The adapter's lifetime is intentionally separate from the common source repository lease. Its shader strings are immutable copies in the preprocessed `Program`; its native include error objects belong to the adapter instance. The caller must keep the adapter open until all asynchronous compiler work that can access it has fully completed, then close it. Do not release it merely because a returned future was cancelled unless the compiler guarantees that the underlying task has stopped.

GitHub Actions Build succeeded for both loader-specific adapter commits:
- Fabric adapter: `9d9646c7199a7497456a46e30421b9a42fbd93d1`;
- NeoForge adapter: `3998c3618fcb63ccedb89414a7a149439dc41a27`.

**Still not implemented:** there is no orchestration yet that creates a `RenderPipeline`, invokes `PipelineBuilder`, waits for asynchronous compilation, finalizes a pending pipeline, or issues GPU draw commands. These adapters are source-provider building blocks only. They do not make a shader render in-game. The next gate is to inspect the stable `CompiledRenderPipeline.Pending` completion/finalization API and its required render thread, then add a small compile-only/off-screen proof before any visible compositing work.

## 16. Pending pipeline finalization signature verification (2026-12-13)

The loader-local compile-time probes now also reference:

`CompiledRenderPipeline.Pending#finishCompile()`, with the declared return type `CompiledRenderPipeline`.

This call is deliberately isolated in the probe and is not executed:

- Fabric probe commit: `2ea8a82cb1b44b4a69b50e237387ab9c0f2b3af4`;
- NeoForge probe commit: `c6fa16e65ef6d1f0615296f3ec0c19da2668654d`.

For both commits, the GitHub Actions `Build all loader variants` step completed successfully. This verifies that the exact resolved Fabric and NeoForge compile classpaths expose the `finishCompile()` method with the expected return type. The NeoForge workflow run completed successfully; the Fabric run's build step succeeded while its final cleanup was still in progress at the time of this note.

**What this does not establish:** the method's thread affinity, whether it must be called on the render thread, whether it can return `null`, how backend resources are transferred or disposed, or whether calling it more than once is valid. No pending object has been created or finalized at runtime. Do not add a production finalization call until those semantics are established from the pinned stable implementation or a controlled client test.

The next implementation gate is therefore not another guessed wrapper: inspect the stable 26.4 implementation/bytecode for `finishCompile()` and the producer of `Pending`, then design an owner that finalizes exactly once on the correct thread and closes the resulting compiled pipeline on the correct lifecycle boundary.

## 17. Pending compilation lifecycle and render-executor contract (2026-12-13)

The previous section left the pending result's nullability and finalization scheduling unresolved. The following source-level implementation evidence closes those design questions sufficiently to implement a safe orchestration layer, while still keeping runtime validation separate.

### 17.1 Stable compile-classpath contract

Both loader-local API probes now also compile against:

- `PipelineBuilder#compilePipeline(RenderPipeline, RenderPassLayout.Subpass, ShaderSource, Executor)`, returning `CompletableFuture<CompiledRenderPipeline.Pending>`;
- `CompiledRenderPipeline.Pending#finishCompile()`, explicitly treated as nullable via `org.jspecify.annotations.Nullable`.

Probe commits:
- Fabric: `6432fa53a02cb83dc3781e3771edbc26e9037d2b`;
- NeoForge: `0a72421403cde0f7e0d9602aff48cd075bbf232a`.

These probes are compile-time checks only; the workflows determine whether the exact loader classpaths accept these signatures.

### 17.2 PipelineBuilder failure behavior

The inspected 26.4 source implementation of `com.mojang.blaze3d.pipeline.PipelineBuilder` shows:

1. The executor overload delegates through `CompletableFuture.supplyAsync(..., executor)`. Shader lookup, preprocessing/compilation, reflection, and backend pipeline creation are therefore performed by the supplied executor.
2. The synchronous overload builds backend create information and calls `GpuDevice.compilePipeline(createInfo)`.
3. If shader source is missing or shader compilation fails, the builder returns `CompiledRenderPipeline.Pending.NULL`.
4. Otherwise, it returns the backend's pending pipeline object.
5. Temporary SPIR-V shader modules are closed after the backend pending object has been created.

The public `Pending.NULL` implementation returns `null` from `finishCompile()`. A successful future completion therefore does **not** guarantee a usable compiled pipeline: the result of `finishCompile()` must be checked for null and converted into an explicit Shandy compilation failure/diagnostic.

### 17.3 Vanilla's scheduling contract

The inspected 26.4 `net.minecraft.client.renderer.ShaderManager` implementation schedules each pipeline approximately as follows:

```java
pipelineBuilder.compilePipeline(pipeline, subpass, shaderSource, taskExecutor)
    .thenApplyAsync(CompiledRenderPipeline.Pending::finishCompile, reloadExecutor)
```

This establishes a deliberate two-executor lifecycle:

- compile work is submitted to `taskExecutor`;
- `finishCompile()` is submitted to `reloadExecutor`;
- the resource-reload coordinator later applies the completed pipeline set on that same reload executor.

Vanilla's `PipelineCache` also has a synchronous fallback path: it calls `compilePipeline(...).finishCompile()` directly in the cache lookup path. That path is intended for the renderer's synchronous pipeline lookup and can block; Shandy should not copy it for ordinary asynchronous compilation.

The render-thread requirement is particularly important for the OpenGL backend, whose final driver shader/pipeline creation requires the graphics context. The vanilla scheduling pattern is the correct compatibility model: do not call `finishCompile()` inside the worker task, and do not assume that an arbitrary completion thread is safe. Shandy should accept/inject the platform's render/reload executor and finalize there. This does not mean the common module should import `RenderSystem` or otherwise hard-code a loader-specific thread API.

### 17.4 Ownership and failure handling

The source also confirms these lifecycle rules:

- A null result from `finishCompile()` is a normal compile-failure outcome, not a successful pipeline.
- A non-null `CompiledRenderPipeline` is a closeable GPU resource and must have one clear owner.
- The pending object is a one-shot completion handle by design; Shandy must call `finishCompile()` once, on the designated finalization executor.
- The shader-source adapter must remain open until the asynchronous compile stage has finished reading it. It can be closed after the compile future completes, not merely when finalization completes, because the frontend compile path has already closed its temporary shader modules before returning the pending backend object.
- The resulting compiled pipeline must remain open while any render pass can bind it, and be closed only after it is removed from the active cache and no in-flight render pass can use it.
- Cancellation of a dependent future must not be treated as proof that underlying compilation has stopped. Release the shader source only after the actual compile task/future has reached a terminal state.

### 17.5 Evidence and version caveat

The source implementation inspected for this section is the 26.4 decompiled/source mirror repository:
- `src/com/mojang/blaze3d/pipeline/PipelineBuilder.java`;
- `src/com/mojang/renderpearl/backend/api/BackendRenderPipeline.java`;
- `src/com/mojang/blaze3d/pipeline/PipelineCache.java`;
- `src/net/minecraft/client/renderer/ShaderManager.java`.

Repository: `mc-dataminning/build-changes`. The implementation is stronger evidence than older 26.3 Javadocs or the 26.4-rc-1 mirror, but it is still a third-party source mirror rather than Mojang's published source. The exact method signatures are independently compile-checked by Shandy against both pinned loader classpaths. Keep this distinction in mind when updating Minecraft: re-check the corresponding stable source and repeat the compile probes.

**Implementation decision:** the next production component should be a loader-local pipeline compilation coordinator with an injected compile executor and render/finalization executor. It should produce a typed success/failure result, close the native shader source after compile completion, finalize the pending handle exactly once on the finalization executor, and transfer ownership of a non-null compiled pipeline to a closeable cache entry. No draw calls should be added until that lifecycle is independently tested.

## 18. Common pipeline compilation lifecycle coordinator

The common module now contains `PipelineCompilationCoordinator`:

- `common/src/main/java/dev/chunkover/shandy/runtime/PipelineCompilationCoordinator.java`
- tests: `common/src/test/java/dev/chunkover/shandy/runtime/PipelineCompilationCoordinatorTest.java`

Its `finalizeOn` operation accepts an already-started compilation future, the closeable native shader source, the platform-supplied finalization executor, and a one-shot pending-result finalizer. It enforces this order:

1. Wait for the actual compilation future to reach a terminal state.
2. Close the shader source provider, whether compilation succeeded, failed, or was cancelled.
3. If compilation failed, propagate the failure and do not finalize.
4. Otherwise schedule pending finalization on the supplied executor.
5. Convert a nullable compiled-pipeline result into `Optional`; empty means the backend returned its failure sentinel.
6. If source closure also fails while compilation has failed, preserve the compilation failure and attach the close failure as suppressed.

The coordinator deliberately does not select or discover the Minecraft render executor. The Fabric and NeoForge adapters must provide the correct executor from their runtime integration; the common module remains independent of Minecraft classes and thread APIs.

The tests cover executor affinity, source-close ordering, nullable failure results, compile-failure propagation, and suppressed close failures. The first CI run found an overly strict assertion about `CompletableFuture`'s exception-unwrapping shape; the assertion was corrected to accept the documented wrapper variation while still requiring the original compilation exception and its suppressed close failure. The production coordinator compiled successfully in the preceding build. Recheck the latest test run before treating the corrected suite as green.

**Scope limitation:** this component coordinates the lifetime boundary only. It does not construct `RenderPipeline`, invoke the Minecraft builder itself, create a GPU device, manage a compiled-pipeline cache, or issue draw commands. Those remain loader-adapter/runtime milestones.


## 19. Loader-local native pipeline compilation entry points

Both loader modules now contain a `MinecraftPipelineCompiler` entry point:

- Fabric: `fabric/src/main/java/dev/chunkover/shandy/fabric/MinecraftPipelineCompiler.java`
- NeoForge: `neoforge/src/main/java/dev/chunkover/shandy/neoforge/MinecraftPipelineCompiler.java`

The entry point accepts an already-preprocessed `ShaderProgramPreprocessor.Program`, a native pipeline identifier, a compatible `RenderPassLayout.Subpass`, and two explicit executors:

- compilation executor: runs Minecraft's asynchronous `PipelineBuilder.compilePipeline(..., executor)` frontend work;
- finalization executor: runs `CompiledRenderPipeline.Pending.finishCompile()` where the caller guarantees render/reload-thread affinity.

It creates the loader-local `MinecraftShaderSource`, constructs a minimal triangle `RenderPipeline` using the synthetic stage identifiers, starts asynchronous compilation, and delegates terminal-state ordering to the common `PipelineCompilationCoordinator`. The builder and shader-source adapter are both closed only after the compilation future terminates. Synchronous setup failures also attempt to close both resources and retain cleanup failures as suppressed exceptions.

The method returns `CompletableFuture<Optional<CompiledRenderPipeline>>`:

- exceptional completion represents a thrown compilation or lifecycle failure;
- `Optional.empty()` represents Minecraft's nullable pending-finalization failure sentinel;
- a present pipeline is transferred to the caller, which becomes its sole owner and must close it on the render thread after it is no longer in use.

**Important limitations:** this is a loader-local compilation entry point, not yet wired into the live resource-reload path or render backend. It does not yet define a compatible pass layout from a real target, select the platform's actual compilation/finalization executors, register a compiled pipeline in a cache, or issue draw calls. Callers must supply a layout/subpass that matches the intended render target. The executor arguments are explicit to prevent silently assuming that the client event loop and Minecraft's render/reload executor are interchangeable.

The API-probe changes that construct the minimal `RenderPipeline` passed CI on both pinned loader classpaths. The two new compiler classes have been committed; their loader build runs are the current verification gate and must be green before this section is treated as build-verified.



## 20. Standard render-pass profiles

The Minecraft 26.4 source inspection identifies the vanilla standard layouts
in `net.minecraft.client.renderer.RenderPassLayouts`:

- `COLOR_ONLY`: one `RGBA8_UNORM` attachment.
- `COLOR_DEPTH`: `RGBA8_UNORM` color plus `D32_FLOAT` depth.
- `DEPTH_ONLY`: one `D32_FLOAT` depth attachment.

Shandy now exposes the loader-neutral `RenderPassProfile` enum and maps its
three standard profiles to the corresponding vanilla first subpass through
`FabricRenderPassLayouts` and `NeoForgeRenderPassLayouts`.

This mapping is deliberately explicit rather than guessing from a target:
the caller must know that the active render pass has the same attachment
formats and topology. A framebuffer's existence or color texture alone does
not establish compatibility. The helper does not create a render pass, inspect
a live target, or submit draw calls.

The source inspection also confirms the vanilla reload pattern: Minecraft
shares a `PipelineBuilder`, compiles required pipeline/subpass pairs on its
background `taskExecutor`, finalizes pending compilations on the supplied
`reloadExecutor`, builds a replacement `PipelineCache`, swaps it into
`RenderSystem`, and closes the previous cache after replacement. This is
useful lifecycle evidence, but Shandy does not depend on vanilla's private
`ShaderManager` internals. The inspected source is a third-party decompiled
mirror; method signatures used by Shandy are separately validated by the
Fabric and NeoForge Gradle builds.

The next integration step is to bind these standard profiles to real Shandy
render-pass creation and active-target selection, then exercise the result in
a running Minecraft client. Until that exists, this is a profile mapping API,
not proof of rendered Shandy effects.
