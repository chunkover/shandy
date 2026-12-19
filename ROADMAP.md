# Roadmap

This roadmap separates implemented foundations from proposed architecture. A checked build task does not imply that runtime rendering works.

## Phase 0 — Project foundation (complete)

- [x] Establish repository and project identity.
- [x] Define loader-independent effect descriptors.
- [x] Define immutable ordered pipeline model and builder.
- [x] Add validation tests for the public API.
- [x] Configure Fabric and NeoForge modules.
- [x] Pin initial Minecraft 26.4 and Java 25 targets.
- [x] Add GitHub Actions build workflow.
- [x] Verify a successful build of all loader variants (2026-12-13, commit `284a716`).

Still pending in this phase:
- [x] Add Gradle wrapper (`gradlew`, `gradlew.bat`) and verify wrapper-based CI builds (2026-12-18; full Build workflow passed on commit `d2cfb126`).
- [x] Choose and add Apache-2.0 project license.

## Phase 1 — Runtime foundation

Goal: execute one minimal, real rendering pass safely on both loaders.

- [x] Record the Minecraft 26.4 rendering architecture and Fabric event-stage findings in `docs/MINECRAFT_26_4_RENDERING_RESEARCH.md`.
- [x] Inspect the 26.4-rc-1 `PipelineBuilder`, `RenderPipeline.Builder`, shader reflection, uniform binding, and `RenderPass` APIs; document the fullscreen-pass constraints.
- [x] Add loader-local compile-time probes for the shader source, pipeline builder, pending finalization, and executor-overload signatures against the exact resolved stable 26.4 Gradle classpaths; runtime semantics remain a separate verification gate.
- [x] Extend the loader-neutral source contract with GLSL include lookup and immutable shader-source snapshots, including duplicate/blank-entry validation tests.
- [x] Add an atomic shader-source repository that publishes reload generations while preserving snapshots captured by in-flight compilation.
- [x] Add scoped snapshot leases and deferred generation disposal for generation-owned native resources.
- [x] Add loader-neutral shader resource identity, initial vertex/fragment stage identifiers, and a source lookup interface with validation tests (source resolution adapters and compilation remain pending).
- [x] Inspect exact Fabric API 0.169.3+26.4 event/context sources and NeoForge 26.4.x event sources; record the loader asymmetry in the rendering research document.
- [ ] Reconcile the inspected NeoForge 26.4.x branch source with the exact pinned NeoForge artifact version before implementing adapters.
- [x] Define backend lifecycle states and a pure transition validator (`BackendLifecycle`).
- [x] Implement a common lifecycle-managed backend base with render-thread guards, partial-init cleanup contract, idempotent close, and retryable cleanup failure.
- [x] Define the loader-neutral render-thread executor contract and thread-affinity assertion.
- [x] Define immutable backend capability reporting.
- [x] Integrate the lease-aware resource registry into `AbstractRenderBackend`, including render-thread destruction dispatch, handle invalidation on shutdown, and cleanup-failure coverage.
- [x] Import the Minecraft main color view as a frame-scoped borrowed input with explicit callback-only validity.
- [x] Expose the optional validated Minecraft main depth view alongside the main color view in frame-scoped snapshots.
- [x] Register Fabric API 0.169.3+26.4 `AFTER_RENDER_PASS` and expose the main color view synchronously.
- [x] Register NeoForge 26.4.x `RenderLevelStageEvent.AfterLevel` and expose the main color view synchronously.
- [x] Implement a one-time off-screen RenderPearl clear-pass probe on Fabric and NeoForge, using the backend-owned lease-aware resource registry (build verified; in-game smoke test pending).
- [x] Implement render-thread creation/destruction for the probe's transient GPU texture and view.
- [ ] Verify the minimal pass in an actual Minecraft client on both loaders. See `docs/CLIENT_RUNTIME_SMOKE_TESTING.md` for the staged client-test strategy.
- [ ] Test window resize and resource reload invalidation of backend-owned GPU resources.
- [ ] Test partial initialization failure and cleanup.

Acceptance criteria:
- A reproducible client run demonstrates actual output.
- No common API type exposes loader-specific classes.
- Resource lifecycle tests cover creation, invalidation, recreation, and disposal.
- Unsupported capabilities fail with actionable diagnostics.

### Shader source ingestion

- [x] Define immutable shader source maps and atomic reload snapshots in common.
- [x] Register Fabric client resource reload listener for Shandy shader assets.
- [x] Load vertex, fragment, and include source text from active resource packs.
- [x] Add equivalent NeoForge resource reload integration.
- [x] Centralize loader-relative shader/include path mapping in a common resource catalog and cover namespace, stage, include, duplicate, and builder-lifecycle behavior with unit tests.
- [x] Share transactional source-read/catalog-build/publication logic across Fabric and NeoForge, with tests proving failed reads and invalid catalogs preserve the previous generation.
- [ ] Add loader-level tests for resource-pack priority, missing stages, and reload failure.
- [x] Add loader-neutral recursive GLSL include preprocessing with cycle detection, diagnostics, and source-line mapping.
- [x] Prepare complete vertex/fragment programs against one resolver, with immutable per-stage source maps and structured failure diagnostics.
- [x] Add a common lease-aware compiled-pipeline cache with atomic generation replacement and deferred disposal while old render operations hold leases.
- [x] Add cache lifecycle tests for replacement, outstanding leases, shutdown, exactly-once disposal, and configured graphics-thread disposal dispatch.
- [x] Add a stale-safe reload coordinator that serializes publication, rejects obsolete compilation results, and disposes discarded candidates on the configured graphics executor.
- [x] Connect source-generation leases, paired-stage preprocessing, backend compilation futures, and newest-request-wins pipeline publication through `ShaderPipelineReloader`.
- [x] Add `ShaderPipelineRuntime` to own the empty-to-populated pipeline cache, reload coordinator, and source-to-pipeline reloader with ordered shutdown.
- [x] Test overlapping reloads, explicit invalidation, empty results, compilation failures, and coordinator shutdown.
- [x] Add matching Fabric and NeoForge fullscreen-triangle RenderPearl pass executors with explicit input/output separation, sampler binding, viewport setup, and command submission.
- [x] Construct per-program ShaderPipelineRuntime instances from Fabric and NeoForge services, including render-thread device lookup, asynchronous compilation, cache publication, resource-reload fan-out, and client-shutdown teardown.
- [ ] Expose a safe public compiled-pipeline lease/draw path to consumers and connect it to fullscreen execution.
- [x] Add a transactional common owner for two distinct, equally-sized fullscreen intermediate targets, including failure-safe replacement and cleanup tests.
- [x] Wire transactional target pairs into Fabric and NeoForge chain callbacks and route each chain pass to its declared input/output views.
- [x] Add the owned intermediate target, fullscreen execution, and final composition path.
- [x] Verify visible single-pass output in an actual Minecraft 26.4 Fabric client (2026-12-14; exaggerated posterization diagnostic visibly changed the world image).
- [ ] Verify visible output and ordered-chain execution in an actual Minecraft client on NeoForge.

Both adapters publish shader source snapshots, compile registered programs, expose leases, and execute fullscreen triangle passes. The common post-processing facade is connected to single-effect and ping-pong chain backends. Bundled grayscale, invert, sepia, parameterized saturation and vignette, and separable Gaussian blur effects are available. Vignette parameters are uploaded through encoder-scoped transient uniform memory using the device's required offset alignment. The main remaining Phase 1 acceptance gap is an actual client smoke test on both loaders; render-stage parity and broader resource-reload/resize validation remain open.

## Phase 2 — First consumer experience

Goal: prove that Shandy is usable by another mod, not just internally.

- [x] Add Fabric and NeoForge example consumer mods with JAR-layout verification; actual client execution remains pending.
- [x] Implement built-in grayscale, invert, sepia, saturation, vignette, and separable Gaussian blur fullscreen effects through the common facade and both loader backends (source/build verified; new effects still need in-game visual verification).
- [x] Connect effect parameter schemas and immutable parameter blocks to single-effect and chain execution; upload parameterized blocks through RenderPearl transient uniform memory.
- [x] Add high-level Java API for the currently supported world-to-screen post-processing stage.
- [x] Document current effect availability, the supported world-to-screen domain, and the vignette parameter ABI.
- [x] Add the initial loader-neutral community effect-provider SPI (`EffectRegistry`, `EffectDefinition`, `ShandyEffectProvider`) and connect custom effect resolution to both loader execution paths; client verification pending. See `docs/COMMUNITY_EFFECT_EXTENSIONS.md`.
- [x] Add Fabric and NeoForge consumer-mod examples with a namespaced parameterized GLSL effect, provider registration, and JAR-layout verification. Actual client execution remains pending. See `examples/community-effect/` and `examples/community-effect-neoforge/`.
- [ ] Publish API documentation and an initial compatibility matrix.

Acceptance criteria:
- [x] Both example consumer mods compile against the public Shandy API and pass JAR-layout verification.
- [x] Verify the Fabric example consumer mod's single-pass custom effect in an actual Minecraft 26.4 client (2026-12-14).
- [x] Verify the Fabric two-pass example chain in an actual Minecraft 26.4 client (user-reported successful run, 2026-12-14; screenshot not retained).
- [ ] Verify the NeoForge example in an actual client.
- Reload and resize behavior are demonstrated.
- API docs distinguish supported behavior from future plans.

## Phase 3 — Typed render graph

Goal: evolve the ordered descriptor API into a validated dataflow model. The declaration/compiler layer, SSA-style versioned graph, transient allocation, and first native fullscreen color-pass execution path are implemented in `docs/RENDER_GRAPH.md`; broader render-stage and attachment semantics remain open.

- [x] Define initial typed resource descriptors, formats, dimensions, usages, and ownership classes (resource versions remain pending).
- [x] Define immutable pass read/write declarations (typed slots and explicit resource versions remain pending).
- [x] Validate resource references, basic sampled/attachment usage, single-writer rules, and read-before-produce constraints.
- [x] Detect dependency cycles and invalid read/write ordering.
- [x] Produce deterministic topological execution plans.
- [x] Validate edge-level format, dimensions, sample count, and usage compatibility through typed pass slots.
- [x] Distinguish sampled graph inputs from attachment-load dependencies with explicit `InputAccess` semantics and usage validation.
- [x] Model attachment LOAD/CLEAR/DONT_CARE and STORE/DISCARD intent in output slots, with compiler validation for previous-version dependencies and discarded outputs.
- [ ] Map all declared attachment load/store operations to native RenderPearl render-pass semantics.
- [ ] Map graph regions to valid Minecraft render stages.
- [ ] Add structured graph diagnostics and human-readable plan dumps.
- [x] Add pure unit tests for validation and scheduling.

Acceptance criteria:
- Invalid graphs fail before GPU allocation.
- Equivalent graph inputs produce stable plans.
- Diagnostics identify the exact pass/resource and reason for failure.

## Phase 4 — Resource lifetime and safe optimization

- [x] Add a pure generation-token primitive for invalidating stale resource handles (`ResourceEpoch`).
- [x] Define loader-neutral opaque resource handle, owner, and lifetime value types.
- [x] Implement a generic lease-aware registry with unregister, epoch invalidation, deferred destruction, and borrowed-resource protection.
- [x] Integrate resource registration/acquisition/invalidation with the common backend lifecycle and render-thread executor.
- [x] Model imported, transient, persistent, history, and exported resource ownership in graph descriptors and compiler validation.
- [ ] Implement resource invalidation matrix for reload, resize, world/session changes, and backend recreation.
- [x] Add pure transient resource lifetime analysis over exact SSA resource versions.
- [x] Produce deterministic alias groups for compatible transient resources with non-overlapping live intervals.
- [x] Materialize transient alias groups through the backend registry with lease-aware lifetime and transactional rollback.
- [x] Add Fabric and NeoForge RenderPearl texture factories for single-sample RGBA8, RGBA16F, and DEPTH32F transient allocations; storage and multisampling are explicitly rejected.
- [x] Add loader-neutral compiled pass dispatch with named slot resolution and execution-scoped resource leases that can remain alive across backend command recording and submission.
- [x] Connect typed graph color slots to native RenderPearl fullscreen color-pass attachment binding and shared command-encoder recording on Fabric and NeoForge (one sampled color input and one color output).
- [x] Bind an optional native depth attachment alongside a graph color attachment, with loader-neutral pipeline profiles for RGBA8/D32 and RGBA16F/D32 layouts.
- [x] Expose a loader-neutral resolver that binds callback-scoped Minecraft main color/depth snapshots to validated graph version-zero inputs.
- [x] Add a common end-to-end graph runtime that compiles, plans, allocates transient resources, executes passes, and owns execution/allocation scopes.
- [x] Route Fabric and NeoForge native graph executors through the common allocated-graph execution scope while retaining the legacy low-level entry point.
- [x] Model loader-neutral GRAPHICS/COMPUTE pass kinds and STORAGE_READ/storage-write access semantics in the versioned graph compiler; native compute allocation and dispatch remain pending.
- [x] Add explicit backend capability flags for compute, general storage, storage-buffer allocation, multiple color attachments, and buffers; gate graph allocation on required capabilities.
- [x] Add a typed loader-neutral buffer descriptor, lease-aware allocation/retirement, and backend capability-gated buffer allocation entry point.
- [x] Add Fabric and NeoForge RenderPearl native buffer allocation for uniform/vertex/index/indirect/copy usages, plus Vulkan-only shader-storage buffer usage through a narrowly scoped RenderPearl usage translation.
- [x] Add Vulkan-only RGBA8/RGBA16F storage-image allocation and native storage-image descriptor writes through a separate Shandy texture-usage marker.
- [x] Expose lease-scoped backend-neutral buffer upload and buffer-to-buffer copy operations, typed graph buffer slots, and unified frame-batch transfers.
- [x] Support explicit MAP_WRITE allocations through scoped RenderPearl mapped views; reject mapped writes during an active Shandy GPU batch to preserve command ordering.
- [x] Execute standalone COPY_SOURCE → COPY_DESTINATION graph passes in the shared native command batch, including whole-buffer and explicitly bounded subrange copies with compile-time bounds validation; multi-buffer transfer passes remain pending.
- [x] Derive backend-neutral buffer write-to-read barrier plans from the SSA producer/consumer schedule and expose them through the unified prepared/allocated graph.
- [x] Translate graph-derived buffer barrier plans into native Vulkan `VkBufferMemoryBarrier` command buffers before graph consumer passes; use ordered native Vulkan copy command buffers for graph transfer producers.
- [x] Derive backend-neutral texture image-memory dependencies and old/new layouts from the versioned graph, including attachment, sampled, and storage access paths.
- [x] Translate graph-derived texture barrier plans into native Vulkan `VkImageMemoryBarrier` commands before producer/consumer passes, including initial storage-image `UNDEFINED` → `GENERAL` transitions and tracked old/new layouts across ordered consumers.
- [x] Cover storage-image initialization, compute-write-to-storage-read, compute-write-to-sampled-graphics transitions, attachment LOAD, and externally seeded version-zero behavior in common planner tests.
- [ ] Add queue-family ownership transfers and external-resource initial-layout declarations. Current native synchronization requires RenderPearl's graphics queue; compute-stage barriers require a shared graphics/compute queue family.
- [x] Define a common immutable shader binding layout for uniform/storage buffers, sampled/storage textures, samplers, access modes, visibility, and deterministic binding locations.
- [x] Resolve shader binding layouts against unified graph slots and validate stage visibility, access intent, resource usage, texture format, and minimum buffer size.
- [x] Compile the RenderPearl-supported uniform-buffer and combined-image-sampler subset into matching Fabric/NeoForge pipeline layouts and bind graph resources by shader uniform name; storage bindings and independent samplers remain unsupported in this automatic adapter. The low-level Vulkan descriptor-pool facade separately supports explicit storage-buffer and storage-image writes.
- [x] Add compute-stage shader source ingestion and include preprocessing for `.csh` assets on Fabric and NeoForge; native compute compilation and dispatch remain pending.
- [x] Validate explicit GLSL compute local-size declarations against pipeline descriptors after include expansion, including continued object-like integer macros, nested arithmetic/bitwise expressions, and bounded shifts; specialization IDs and full GLSL constant-expression conformance remain unsupported.
- [x] Define a loader-neutral compute pipeline descriptor with compute-only binding visibility and validated workgroup dimensions; native pipeline compilation and dispatch remain pending.
- [x] Add a common compute pipeline runtime with source-generation leases, newest-request-wins compilation publication, and dispatch-scoped pipeline lifetime.
- [x] Resolve logical compute workload extents into backend-limit-checked workgroup counts, including rounded-up edge groups; native pipeline compilation, binding, synchronization, and dispatch remain pending.
- [x] Define an optional native compute execution-provider contract with device limits, batched dispatch/barriers, and GPU-completion-based pipeline retention.
- [x] Add a constrained Fabric/NeoForge Vulkan path for caller-supplied SPIR-V pipeline creation, descriptor-set binding, and dispatch recording through RenderPearl's active encoder when graphics and compute share a queue family.
- [ ] Integrate the Vulkan path with `ComputePipelineRuntime`, native device-limit queries, graph resource binding, and completion-aware retention of all descriptor-referenced resources. Graph-derived buffer barriers are now recorded by the unified graph executor; keep compute capabilities disabled until the complete path is verified.
- [x] Retain unified graph texture/buffer leases alongside compute pipeline leases until the native backend's GPU-completion stage settles; release on both successful and failed completion.
- [x] Add a drainable common disposal dispatcher and `ComputePipelineRuntime.shutdownAsync()` that stop new work and await active compute work plus nested disposal tasks.
- [x] Move Fabric and NeoForge synchronous GPU-resource cleanup to the head of `Minecraft.close()`, after their earlier stopping events and before Minecraft tears down renderer resources.
- [ ] Create loader-owned compute runtimes and integrate `shutdownAsync()` with a verified shutdown-time render-task pumping strategy; do not block the render thread or advertise compute capability before this is complete.
- [x] Map graph color/depth attachment LOAD, CLEAR, DONT_CARE, STORE, and DISCARD operations to RenderPearl attachment descriptors, with dedicated previous-version inputs for LOAD.
- [x] Add loader-neutral configurable color/depth/stencil attachment clear values and map them to RenderPearl clear descriptors.
- [x] Support in-place transient SSA version storage for attachment LOAD when the previous version has no later readers; reject unsafe overwrites.
- [ ] Eliminate dead passes and redundant copies when preconditions are proven.
- [ ] Add pass fusion only with explicit semantic constraints.
- [ ] Keep approximate quality changes separate and opt-in.
- [ ] Add per-pass profiling and allocation diagnostics.

Acceptance criteria:
- Tests prove allocator does not alias overlapping live resources.
- Optimizer tests verify declared semantic equivalence or explicitly mark approximation.
- Before/after graph plans are inspectable.
- Performance claims include reproducible benchmarks.

## Phase 5 — Unified render domains

- [ ] Specify Screen and HUD domain semantics and ordering.
- [ ] Specify World-stage inputs and availability.
- [ ] Design and test entity-local isolation/compositing strategy.
- [ ] Define Block domain semantics (material path vs overlay/composite).
- [ ] Define Texture import/transform/export ownership.
- [ ] Define Custom domain extension contract.
- [ ] Document domain-specific limitations and adapter differences.

## Phase 6 — Compatibility and ecosystem

- [ ] Test coexistence with Sodium and Iris where supported.
- [ ] Maintain a versioned compatibility matrix.
- [ ] Add diagnostics for unsupported renderer configurations.
- [ ] Stabilize public API and semantic versioning policy.
- [ ] Publish stable documentation and consumer examples.

## Non-goals for early milestones

- Transparent support for arbitrary GPU APIs.
- Replacing Minecraft's renderer.
- A full visual node editor.
- A huge built-in effect catalogue before the execution model is reliable.
- Claiming compatibility without actual test results.

- [x] Add a separate typed SSA buffer graph, usage validation, deterministic dependency compiler, transient buffer live-interval/alias planner, backend capability-gated allocation, and scoped pass executor with lease retention.
- [x] Add a unified typed texture-and-buffer graph compiler, merged dependency schedule, combined scoped executor, transactional dual-allocation runtime, and transient lifetime replanning against the merged order.
- [x] Resolve immutable shader binding layouts against unified graph pass slots with stage/access/format/usage/minimum-size validation and explicit sampler injection; native RenderPearl bind-group creation and binding commands remain pending.
- [x] Add public Fabric and NeoForge mixed-graph APIs, with loader-native allocation factories and one RenderPearl command encoder/submission; buffer uploads/copies join the active batch.