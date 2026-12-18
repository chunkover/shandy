# Typed Render Graph (initial compiler contract)

This document describes the first loader-independent render-graph model. It is a declaration and validation layer; it does not allocate GPU objects or replace the existing fullscreen executor.

## Resource descriptors

Each `RenderResourceDescriptor` has:
- a namespaced stable ID;
- a pixel format (`RGBA8`, `RGBA16F`, or `DEPTH32F`);
- dimensions, either both resolved positive values or both zero while unresolved;
- a positive sample count;
- explicit usages (`SAMPLED`, `COLOR_ATTACHMENT`, `DEPTH_ATTACHMENT`, `STORAGE`);
- an ownership class (`IMPORTED`, `TRANSIENT`, `PERSISTENT`, `HISTORY`, or `EXPORTED`).

Descriptors are immutable metadata. They are not native textures, views, or handles. Imported resources must be sampleable and cannot be written by graph passes.

## Pass declarations

A pass declares resource IDs it reads and writes. The initial model treats each resource ID as one logical version:
- a pass cannot read and write the same ID;
- repeated references are rejected;
- every reference must resolve to a declared resource;
- reads require sampled usage;
- writes require color-attachment usage, or depth-attachment usage for `DEPTH32F`;
- one resource may have at most one writer;
- transient/persistent/exported resources must be produced before they are read;
- imported and history resources may be read without a graph-local writer.

Multiple writes to one resource are deliberately rejected until explicit resource versions and write-after-write semantics are modeled. This avoids silently guessing which version a pass consumes.

## Compilation

`RenderGraphCompiler.compile` validates declarations before any GPU allocation and returns an immutable `CompiledGraph`:
1. Validate unique resource and pass IDs.
2. Validate all resource references and usage compatibility.
3. Build writer-to-reader dependencies.
4. Produce a deterministic topological order, using namespaced pass IDs to break ties.
5. Reject dependency cycles.

The compiler preserves the declared resource descriptors in the result. The current compiler does not infer formats, dimensions, sample counts, barriers, aliasing, or loader-specific render stages.

## Current limitations and next work

- Resource versions are not yet explicit; each resource has at most one writer.
- Dimension expressions and relative sizing are not implemented.
- Format/sample compatibility across edges is not yet modeled because passes do not yet declare typed input/output slots.
- There is no GPU allocator, transient lifetime analysis, pass fusion, dead-pass elimination, or backend execution path.
- History resources are accepted as externally seeded inputs; history ping-pong and invalidation are future work.

The next graph milestones should add typed pass slots and resource versions, then validate format/dimension/sample compatibility. Only after those contracts are stable should the graph compiler be connected to loader GPU allocation and scheduling.

## SSA resource versions and typed pass slots

The next API layer is represented by `VersionedRenderGraph` and
`VersionedRenderGraphCompiler`. It is additive: the original simple
`RenderGraph` remains available while consumers migrate.

A `ResourceVersion(resourceId, version)` identifies one immutable logical
value. Version zero is an externally seeded value and is accepted only for
`IMPORTED` or `HISTORY` resources. Graph-produced values use positive
versions. A resource version has exactly one producer.

Each pass declares named `InputSlot` and `OutputSlot` entries. A slot has a
`SlotType` describing accepted pixel formats and optional exact dimensions
and sample count (zero means unconstrained). Input slots additionally declare
an `InputAccess`: `SAMPLED` (the default) requires sampled usage, while
`ATTACHMENT_LOAD` represents the previous contents of an attachment and
requires the matching color/depth attachment usage. The latter is not a shader
texture binding. Compilation checks slot constraints, access usage, and
ownership rules against the referenced resource descriptor.

Each output slot also carries explicit `AttachmentOps`:
- `LOAD` preserves the previous attachment contents and therefore requires
  the immediately preceding SSA version as an input to the same pass;
- `CLEAR` initializes the output attachment with the pass clear value;
- `DONT_CARE` declares that prior attachment contents are not needed;
- `STORE` preserves the produced contents for later consumers;
- `DISCARD` declares that the result will not be consumed or exported.

The default output-slot constructor uses `CLEAR + STORE` with transparent
black for color and depth 1.0. `AttachmentClearValue.color(...)` and
`AttachmentClearValue.depth(...)` allow callers to provide explicit clear
values; depth is validated in `[0, 1]` and stencil in `[0, 255]`. The
compiler rejects a `LOAD` without an `ATTACHMENT_LOAD` input for its previous
version, a discarded version that has a reader, and a discarded exported
resource. Version 1 may load externally seeded version 0 from a history
resource. These are graph-level semantic checks; loader adapters must map
the declared operations and clear values to native attachment behavior.

Every produced version N greater than one must consume version N-1 in the
same pass to preserve the SSA update chain. This predecessor dependency is
required even when the attachment uses `CLEAR` or `DONT_CARE`; those load
operations mean the prior pixel contents are not preserved, not that the
resource-version lineage is skipped. A pass may read version N and write
version N+1 without violating the no-read/write-same-version rule.

The versioned compiler:
1. validates unique resource, pass, and produced-version identities;
2. validates slot format, dimensions, sample count, and resource usage;
3. validates version-zero seeding and producer existence;
4. derives dependencies from exact input versions;
5. emits a deterministic topological order and rejects cycles.

This is still a CPU-side graph contract. It does not yet describe attachment
load/store operations, barriers, resolve behavior, relative dimensions,
subresource ranges, or physical allocation. The legacy non-versioned compiler
is retained for the original simple graph API; new graph features should
target the versioned model.

## Transient lifetime analysis and allocation aliasing

`TransientResourcePlanner.plan(compiledGraph)` performs deterministic CPU-side
lifetime analysis over the compiler's ordered SSA pass list. For each produced
transient resource version it records the producer pass as the first use and
the final consuming pass as the last use. A version with no consumers therefore
has a one-pass lifetime.

The planner uses a deterministic greedy interval allocator. A physical
allocation slot can be reused only when its previous interval ends strictly
before the next interval begins. This deliberately treats resources used in
the same pass as overlapping. Reuse additionally requires an exact match for
format, resolved or unresolved dimensions, sample count, and the complete
declared usage set. If any property differs, a distinct slot is assigned.

Only `TRANSIENT` resource versions participate. `IMPORTED`, `PERSISTENT`,
`HISTORY`, and `EXPORTED` resources remain outside this alias plan and keep
their independent ownership semantics. The result exposes immutable live
intervals, resource-version-to-allocation assignments, allocation groups, and
explicit in-place predecessor relationships.

A version produced with attachment `LOAD` may share the previous SSA version's
physical allocation when the previous version's final use is that same pass.
The planner marks this as an in-place predecessor edge, and the allocator
validates that the only overlapping interval is this exact same-resource,
next-version pair at the pass boundary. If the previous version has any later
reader, planning fails instead of overwriting data that remains live. This
allows attachment contents to survive a version update without a copy while
preserving ordinary alias safety for all other resources.

The versioned graph rejects a pass that reads and writes the exact same
resource version. Updating a resource must use distinct SSA versions, with
version N consuming N-1 when N is greater than one.

This planner is not yet connected to Fabric or NeoForge GPU allocation. It
does not implement texture creation, alias barriers, attachment transitions,
subresource tracking, or runtime resize/reload invalidation. Those remain
backend integration work rather than behavior implied by this CPU plan.

## Native storage-buffer allocation capability

`STORAGE_BUFFER_RESOURCES` means a backend can allocate buffers with native shader-storage usage; it does not imply shader descriptor binding or compute dispatch. Fabric and NeoForge also provide a constrained Vulkan-only storage-image path for RGBA8 and RGBA16F. Shandy tags those textures with a reserved marker, and a narrowly scoped `VulkanConst.textureUsageToVk` Mixin translates it to `VK_IMAGE_USAGE_STORAGE_BIT`. Storage-image descriptor writes use `GENERAL` layout and validate device identity, marker usage, lifetime, and declared format. These low-level operations do not enable compute graph execution or automatic graph binding; the markers are rejected on OpenGL and are never public RenderPearl usage flags.

## Backend resource materialization

`TransientResourceAllocator.allocate(plan, registry, factory)` bridges the
CPU alias plan to the existing lease-aware `ResourceRegistry`. It validates
that the plan covers each transient live interval exactly once, that alias
members have matching physical compatibility, and that their live intervals
do not overlap. Each alias group is materialized once through a backend
`ResourceFactory`; all logical SSA versions in that group resolve to the
same opaque `ResourceHandle`.

The returned `AllocationSet` acquires scoped `ResourceLease` instances by
logical resource version. Closing the set unregisters its owned handles in
reverse creation order. Existing leases remain valid until they close, after
which the registry dispatches the factory destroyer according to its
configured destruction executor. If creation of a later group fails, already
registered groups are unregistered and destroyed transactionally; a resource
created immediately before a registration failure is destroyed directly.

The allocator is loader-neutral and deliberately does not implement native
texture creation. Fabric and NeoForge still need concrete factories, correct
render-thread dispatch, GPU usage/format mapping, and graph execution wiring.
The allocator's current contract is therefore a tested resource-lifecycle
bridge, not a claim that render-graph resources are already allocated by the
Minecraft runtime.

A ready `RenderBackend` also exposes
`allocateTransientResources(plan, factory)`. The call is render-thread
confined and uses the backend's own epoch-scoped registry, so its resources
participate in the same invalidation and deferred-destruction rules as other
backend-owned resources. Allocation is rejected before backend initialization
and after shutdown has begun. Closing an allocation set retires its handles;
backend invalidation can also retire them, while outstanding leases continue
to defer physical destruction safely.

## Fabric and NeoForge native texture factories

Both loader backends now provide a native RenderPearl texture factory for
transient graph allocations. Their internal `allocateGraphResources(plan)`
entry points use the backend's own registry and create one texture/view pair
per physical alias group. The allocator's logical resource versions in that
group share the same lease-managed allocation.

The initial native mapping is deliberately narrow:

| Graph format | RenderPearl format |
| --- | --- |
| `RGBA8` | `RGBA8_UNORM` |
| `RGBA16F` | `RGBA16_FLOAT` |
| `DEPTH32F` | `D32_FLOAT` |

`SAMPLED` maps to texture-binding usage. Color and depth attachment usages
map to RenderPearl render-attachment usage, with descriptor validation keeping
color and depth formats in their respective attachment roles. The factory
rejects unresolved dimensions, sample counts other than one, and
`STORAGE` usage instead of silently allocating a resource with weaker
semantics. Texture-view creation is transactional: if view creation fails,
the just-created texture is closed. Final destruction closes the view before
the texture.

This provides native texture materialization for transient graph resources.
It does not by itself imply that every graph pass shape can be rendered.
The initial fullscreen graph executor described below consumes these
allocations for supported color-only passes. Imported Minecraft targets,
depth attachment execution, barriers/transitions, history resources,
resize/reload invalidation, and GPU-completion tracking remain future work.
Fabric and NeoForge compile/runtime verification must be tracked separately;
a successful build does not establish GPU behavior.

## Compiled pass dispatch and execution-scoped slot bindings

`RenderGraphExecutor.execute(compiledGraph, allocations, externalResolver, passExecutor)` walks the compiler's deterministic pass order and resolves each declared input and output slot before invoking the pass callback. Transient versions are acquired from the graph's `AllocationSet`; imported, persistent, history, and exported versions are resolved by the caller. Every binding carries its resource version and descriptor alongside its borrowed value.

For synchronous work, `execute` closes all acquired leases before returning. GPU backends that record commands for later submission must instead use `executeScoped`. Its returned `ExecutionScope` retains every resource lease across all graph passes, so aliases and imported resources remain alive while the command encoder references them. The backend must submit or discard the recorded commands before closing the scope. Closing the scope releases leases in reverse acquisition order. If resolution or pass recording fails, all leases acquired so far are closed and the original failure remains primary; cleanup failures are attached as suppressed exceptions.

This establishes loader-neutral scheduling and resource-binding lifetime semantics. Fabric and NeoForge provide an internal native fullscreen graph executor. It supports one sampled color input, one color output, and an optional depth output with matching resolved dimensions and single-sample attachments. Color and depth are recorded together in one RenderPearl render pass, and graph passes share one command encoder submission. The pipeline is supplied per graph pass by the caller and must be compiled for the corresponding attachment layout. The loader adapters expose `FULLSCREEN_COLOR` (RGBA8), `FULLSCREEN_COLOR_RGBA16F`, `FULLSCREEN_COLOR_DEPTH`, and `FULLSCREEN_COLOR_RGBA16F_DEPTH` profiles.

Transient graph values are `MinecraftTransientTexture` instances; externally seeded values are supplied as native `GpuTextureView` values. Multiple color attachments, arbitrary shader binding layouts, Minecraft main-target import, automatic GPU-completion/fence tracking is not implemented. The unified graph executor records supported native Vulkan buffer and image barriers for graph-produced SSA dependencies. `TextureBarrierPlanner` derives image access/layout transitions, including an initial `UNDEFINED` → `GENERAL` transition before the first compute write to a newly allocated storage image; the Fabric/NeoForge Vulkan adapters translate them into `VkImageMemoryBarrier` commands before producer/consumer passes. External version-zero image initial layouts and queue-family ownership transfers remain importer/backend responsibilities. The native adapter maps color and optional depth attachment load/store operations to RenderPearl attachment descriptors. Color and depth `LOAD` each require the previous SSA version as a dedicated `ATTACHMENT_LOAD` input, separate from the sampled color shader input. Both operations require the previous and next versions to resolve to the same native view. The transient planner co-allocates a previous and next version in-place when the previous version has no later readers; external persistent/history resolvers must likewise return the same view for both versions. Depth `CLEAR` uses 1.0, while color `CLEAR` uses transparent black. Leases remain held through command submission, but this must not be interpreted as a GPU-completion fence. A successful build does not establish actual rendered output; Fabric and NeoForge client verification remains separate.


## Binding Minecraft frame targets as graph inputs

`RenderTargetResourceBindings<T>` bridges the callback-scoped `RenderTargetSnapshot<T>`
to the versioned graph executor without loader-specific types in `common`.
Use `colorOnly(snapshot, colorId)` for the main color view or
`colorAndDepth(snapshot, colorId, depthId)` when a validated depth view is
available. Its resolver resolves only graph version-zero inputs.

The color descriptor must be a matching, single-sample `IMPORTED` RGBA8 or
RGBA16F resource with `SAMPLED` usage. The depth descriptor must be a matching,
single-sample `HISTORY` DEPTH32F resource with `DEPTH_ATTACHMENT` usage; depth
is not implicitly sampleable. Returned leases are borrowed no-op leases and
never close Minecraft-owned views.

Create bindings inside the render-target callback, pass `bindings.resolver()`
to `RenderGraphExecutor.executeScoped`, submit or discard recorded work, close
the execution scope, and then close the bindings before returning. Closing
bindings prevents future resolution but cannot make a retained raw GPU view
safe after the callback. This does not provide a GPU-completion fence.


## End-to-end common graph runtime

`RenderGraphRuntime.prepare(graph)` is the common orchestration entry point.
It compiles the versioned graph and computes its transient lifetime/alias plan
before any native resource allocation occurs. The returned `PreparedGraph`
can then materialize transient resources through a platform-provided
`TransientResourceAllocator.ResourceFactory<T>`, yielding an
`AllocatedGraph<T>`.

An allocated graph executes through `executeScoped(externalResolver, passExecutor)`.
The common runtime resolves all slots and retains their leases in an
`ExecutionScope`. A loader adapter records the native commands in the pass
callback, submits or discards those commands, and then closes the execution
scope. Closing the allocated graph retires its transient allocations; any
outstanding leases defer destruction until their scopes close.

This API deliberately leaves native pipeline selection, render-pass recording,
external-resource lookup, and command submission to the loader adapter. It
does not imply GPU completion: closing the scope after command submission is
not a fence or completion signal. The adapter must still respect the lifetime
contract of imported callback-scoped Minecraft views.


## Compute-pass declarations and storage access

The versioned graph now distinguishes `PassKind.GRAPHICS` and
`PassKind.COMPUTE`. Existing three-argument `Pass` construction remains
source-compatible and defaults to `GRAPHICS`. Compute inputs can declare
`InputAccess.STORAGE_READ`, which requires the resource's `STORAGE` usage;
compute outputs likewise require `STORAGE`. Compute passes cannot declare
attachment-load inputs, and graphics passes cannot declare storage-read
inputs. Use `AttachmentOps.storageWrite()` for compute outputs to explicitly
mark that render-attachment load semantics do not apply.

These declarations are a loader-neutral graph contract, not yet a native
compute implementation. The current Fabric and NeoForge transient texture
factories deliberately reject texture `STORAGE` usage, and the native graph
executors still record fullscreen graphics passes only. Native Vulkan storage-buffer and storage-image allocation paths are available through explicit loader adapters. Storage-image descriptor writes are available through the Vulkan descriptor-pool facade. These low-level APIs do not enable compute graph allocation, automatic graph binding, or ComputeExecutionBackend integration; compute pipeline compilation/dispatch remain separate constrained APIs. A graph
containing compute storage resources can be validated and scheduled, but must
not be passed to the current native execution path until a backend advertises
and implements the required capabilities.

The common runtime derives backend requirements from the compiled graph.
Compute graphs require `RenderCapability.COMPUTE_PASSES` and
`RenderCapability.STORAGE_RESOURCES`; buffer graphs containing storage buffers
additionally require `RenderCapability.STORAGE_BUFFER_RESOURCES`.
`PreparedGraph.allocate(backend, factory)` rejects a backend missing any
required capability before it starts allocation.
Additional capability flags reserve explicit contracts for multiple color
attachments and GPU buffer resources. Fabric and NeoForge still do not advertise
compute or general shader-storage binding support, so compute declarations
cannot be routed into the current fullscreen-only native executor.

## Loader-neutral buffer resources

The common runtime now has a standalone typed buffer allocation contract.
`BufferResourceDescriptor` declares a namespaced ID, byte size, binding
alignment, usage set (`UNIFORM`, `STORAGE`, `VERTEX`, `INDEX`,
`INDIRECT`, `COPY_SOURCE`, `COPY_DESTINATION`, and `MAP_WRITE`), and lifetime
(`TRANSIENT`, `PERSISTENT`, or `EXPORTED`). Alignment is a positive
power-of-two binding constraint; it does not force the total allocation size
to be a multiple of that alignment.

`BufferResourceAllocator` creates a native value through a supplied factory,
registers it in the lease-aware resource registry, and returns an allocation
that can be leased and explicitly retired. Destruction is deferred until all
leases close, and a failed registry registration destroys the just-created
native value. `RenderBackend.allocateBufferResource` enforces render-thread
and READY-state checks, requires `BUFFER_RESOURCES`, and additionally
requires `STORAGE_BUFFER_RESOURCES` for storage buffers.

This is the common allocation/lifetime foundation. Fabric and NeoForge
advertise `BUFFER_RESOURCES`; they advertise `STORAGE_BUFFER_RESOURCES` only
when Minecraft's active device is Vulkan. The native buffer adapter maps the
common storage usage marker to Vulkan's storage-buffer usage bit. This is
allocation and lifetime support only; storage descriptor binding and compute
dispatch remain unavailable.

## Shader binding layout contract

`ShaderBindingLayout` is the common immutable description of shader-visible
resources. Bindings are sorted deterministically by group and binding index,
and duplicate names or locations are rejected. Each binding declares its
resource kind, access mode, shader-stage visibility, and either a minimum
buffer binding size or accepted texture formats. Convenience factories cover
uniform buffers, storage buffers, sampled textures, storage textures, and
samplers.

This is metadata and validation only: native bind-group creation, dynamic
offset binding, texture/sampler pairing, storage access synchronization, and
loader-specific pipeline layout compilation are not implemented by this type.
It is intended to become the shared contract used by graphics and compute
pipeline descriptors rather than introducing separate incompatible binding
systems.


## Compute shader source preparation

Shader resources now recognize the `.csh` extension as
`ShaderStage.COMPUTE`. Both Fabric and NeoForge resource-pack ingestion
include these files in the same immutable shader-source generation used by
graphics stages. `ComputeShaderPreprocessor` resolves one compute source and
expands the existing namespaced GLSL include syntax, returning source maps and
structured missing-stage/include diagnostics.

This closes the source-ingestion and preprocessing layer only. A `.csh` file
is not compiled into a native compute pipeline, and the presence of
`ShaderStage.COMPUTE` does not advertise compute capability. Native pipeline
creation, reflected binding validation, dispatch/workgroup limits, resource
binding, synchronization, and execution remain unimplemented; Fabric and
NeoForge still reject compute graph execution through their capability
contracts.


## Compute pipeline descriptor

`ComputePipelineDescriptor` now provides a common declaration for a compute
shader ID, immutable `ShaderBindingLayout`, and explicit workgroup dimensions.
The descriptor rejects graphics-visible bindings; compute resources must
declare visibility exclusively to `ShaderStage.COMPUTE`. Workgroup dimensions
must be positive, and their invocation product is checked for 64-bit overflow.

The descriptor is intentionally declarative. It does not reflect or rewrite
GLSL `local_size` declarations, enforce device-specific workgroup limits,
compile a native pipeline, create bind groups, or issue dispatches. Those
checks belong in the future backend pipeline compiler, where actual device
limits and shader reflection are available.


## Native RenderPearl buffer allocation

Fabric and NeoForge now have matching native buffer owners backed by
`GpuDevice.createBuffer`. The common buffer descriptor is translated to
RenderPearl usage flags for uniform, vertex, index, indirect, copy-source, and
copy-destination buffers. The backend advertises `BUFFER_RESOURCES` and routes
creation through the common registry-backed allocator, so allocation handles
retain the same epoch, lease, render-thread destruction, and deferred-retirement
semantics as other Shandy resources.

The current RenderPearl buffer contract for this Minecraft target does not
expose a shader-storage usage flag. For Vulkan only, Shandy uses a reserved
internal marker and a narrowly scoped `VulkanConst.bufferUsageToVk` Mixin to
request `VK_BUFFER_USAGE_STORAGE_BUFFER_BIT`. The marker is rejected on the
OpenGL fallback. This adds native allocation only; the public RenderPearl
pipeline/pass APIs used by Shandy do not expose storage-buffer descriptors.
Compute graph dispatch remains unsupported by the general backend capability contract. Vulkan storage-image allocation and descriptor writes are available through the low-level loader bridge, but automatic graph binding and ComputeExecutionBackend integration are not. The descriptor's alignment remains metadata for future
binding-offset validation; allocation size is not rounded or silently changed.


The native buffer owner also exposes bounded upload and buffer-to-buffer copy
operations using RenderPearl's `CommandEncoder.writeToBuffer` and
`copyToBuffer`. Both operations validate ranges without overflow, verify the
required copy-destination/source usage flags, and submit their own encoder.
These are explicit transfer helpers; they are not yet integrated into graph
pass scheduling or a unified frame submission batch. Callers must serialize
them with other work that accesses the same buffers.


## Backend-neutral buffer transfers

Allocated buffer resources can now be accessed through the common
`BufferResourceAccess` contract, which exposes byte size, bounded upload, and
buffer-to-buffer copy without leaking RenderPearl or loader types.
`RenderBackend.writeBuffer` and `copyBuffer` resolve handles through the
backend registry and hold resource leases for the complete transfer call.
Operations are render-thread confined, require a ready backend with
`BUFFER_RESOURCES`, and reject handles that do not resolve to buffer access
objects.

Fabric and NeoForge implement this contract with RenderPearl buffers.
Uploads use the command encoder when `COPY_DESTINATION` is declared. A
`MAP_WRITE` buffer can instead be updated through RenderPearl's scoped mapped
view; this path is synchronous and is rejected while a Shandy command batch is
active so it cannot be reordered around recorded GPU work. Copies require
`COPY_SOURCE` on the source and `COPY_DESTINATION` on the destination. Both
buffers must belong to the same native device. Transfer helpers do not provide
CPU readback or synchronization with arbitrary in-flight graphics work.


## Typed versioned buffer graphs

Buffer resources now have a separate SSA graph contract rather than being
encoded as texture dimensions or texture formats:

- `VersionedBufferGraph` declares `BufferResourceDescriptor` values and
  versioned buffer input/output slots.
- Read slots declare one of uniform, storage, vertex, index, indirect, or
  copy-source access. Write slots declare storage or copy-destination access.
- Graphics passes may consume graphics-visible buffers but cannot produce
  buffer versions in the current backend contract. Compute passes use storage
  access; transfer passes use copy-source/copy-destination slots.
- `VersionedBufferGraphCompiler` validates descriptor usages, version
  producers, previous-version dependencies, and deterministic pass ordering.
- `BufferLifetimePlanner` calculates transient buffer live intervals and
  aliases only non-overlapping resources with identical byte size, alignment,
  and complete usage sets.
- `BufferGraphRuntime.prepare` combines compilation and lifetime planning.
  Its capability requirements are explicit: all buffer graphs require
  `BUFFER_RESOURCES`; graphs containing storage buffers require
  `STORAGE_BUFFER_RESOURCES`; compute graphs additionally require
  `COMPUTE_PASSES` and `STORAGE_RESOURCES`.

`PreparedGraph.allocate(RenderBackend, factory)` materializes each transient
physical alias slot once through the backend's lease-aware buffer allocator.
Logical SSA versions map to their physical allocation slot, and callers can
acquire a version-scoped lease from the allocated graph. Non-transient
persistent/exported values remain externally owned.

This is a separate typed buffer graph alongside the existing texture graph;
mixed texture-and-buffer pass declarations and one unified executor are not
yet implemented. Current Fabric/NeoForge backends do not advertise storage or
compute capability, so preparation and validation of compute graphs do not
imply that they can be allocated or dispatched on those backends. Graphics
buffer writes, CPU readback, graph-integrated transfer batching, and native
compute dispatch remain pending.


### Scoped buffer graph execution

`BufferGraphExecutor.executeScoped` resolves every declared buffer slot in
compiled pass order and supplies a `PassContext` with typed input/output
bindings. Transient versions are acquired from `BufferGraphRuntime.AllocatedGraph`;
persistent and exported versions are resolved by the caller. All leases are
retained until the returned execution scope closes, including on successful
recording, and are released in reverse acquisition order. If resolution or a
pass callback fails, already acquired leases are released before the original
failure is rethrown.

The allocated graph exposes `executeScoped` as a convenience entry point.
The pass callback is still backend-supplied: this executor resolves ownership
and lifetime, but does not itself issue native copy commands, bind shader
resources, dispatch compute, or submit a command encoder. The caller must
submit or discard recorded work before closing the scope.


## Unified texture-and-buffer graph

`UnifiedRenderGraph` now composes the existing `VersionedRenderGraph` and
`VersionedBufferGraph` without weakening either resource type's validation.
`UnifiedRenderGraphCompiler` compiles both typed subgraphs, merges passes
sharing the same namespaced pass ID into one logical pass, and produces one
deterministic topological schedule. Dependencies from both resource domains
participate in the same schedule; a cycle introduced by joining otherwise
valid typed schedules is rejected.

`UnifiedRenderGraphRuntime.prepare` prepares both typed graphs and exposes
the union of their backend capability requirements. Allocation remains
type-specific because texture and buffer resources have different native
creation contracts, but both allocations are owned by one
`UnifiedRenderGraphRuntime.AllocatedGraph`. Allocation is transactional:
if buffer allocation fails after texture allocation succeeds, the texture
allocations are retired.

`UnifiedRenderGraphExecutor.executeScoped` walks the merged pass order.
A logical pass can expose texture inputs/outputs and buffer inputs/outputs
through the same `PassContext`. Transient resources resolve through their
respective allocated graphs; persistent, imported, history, and exported
resources resolve through caller-supplied typed resolvers. All texture and
buffer leases are retained in one execution scope and released in reverse
acquisition order. Recording failures release all acquired leases while
preserving the original exception.

The unified executor provides a common scheduling and lifetime boundary.
Fabric and NeoForge record the merged pass sequence through one native encoder
and one submission, while loader-side recorders translate declarations into
RenderPearl commands. Native compute and storage execution remain unavailable
and are not advertised by either backend.


### Native mixed-graph command submission

Fabric and NeoForge now each provide an internal
`MinecraftUnifiedRenderGraphExecutor`. It opens the same lazy RenderPearl
batch used by fullscreen passes, invokes the common unified executor in its
merged dependency order, and supplies the active `CommandEncoder` to the
loader-side pass recorder. It submits once after every pass has recorded
successfully; a recording failure exits without submitting the partial batch.
The unified execution scope remains open through submission and is then
released.

Native `MinecraftGpuBuffer.write` and `copyTo` now detect this active batch.
When called from a unified pass recorder they append their transfer commands
to the same encoder rather than creating and submitting independent encoders.
Outside an active batch they retain their standalone create/submit behavior.
This makes texture and buffer command recording share a single submission
boundary without introducing RenderPearl types into `common`.

The pass recorder is intentionally loader-internal and low-level: it receives
the native device, encoder, and typed common pass context. It is responsible
for translating each declared pass into valid RenderPearl commands and for
ensuring that commands agree with the declared access modes. Automatic
pipeline/bind-group generation, native storage-buffer bindings, compute
dispatch, readback, and GPU completion fences are still not implemented.


### Public loader entry points

Consumer mods can use the same common graph model on both loaders:

- Fabric: `FabricRenderGraphs.prepare(graph)`,
  `FabricRenderGraphs.allocate(prepared)`, then
  `FabricRenderGraphs.execute(allocated, textureResolver, bufferResolver, recorder)`.
- NeoForge: the identical method contract is exposed by
  `NeoForgeRenderGraphs`.

Preparation is loader-independent. Allocation and execution must occur on
Minecraft's render thread after GPU initialization. The facade creates native
transient textures and buffers through the loader backend, then executes the
merged schedule through the shared command batch. The supplied recorder gets
the native `GpuDevice`, active `CommandEncoder`, and a common
`UnifiedRenderGraphExecutor.PassContext` containing both texture and buffer
slots. This is intentionally an advanced low-level hook; callers remain
responsible for translating pass declarations into valid commands and for
matching native resource access to the declared slot usage.

The graph allocation and execution scope are separate: keep the allocated
graph open while it is reused, and close it when the owning client-side feature
is shut down. Each execute call holds its resource leases through command
submission.


A correctness detail: the unified runtime does not reuse either typed graph's
standalone transient plan. It projects the merged pass order back onto each
resource domain and recomputes both lifetime plans from those projections.
This is required because a dependency in one domain can interleave passes in
the other domain; independently planned alias intervals would otherwise miss
the extended lifetime and could assign overlapping live resources to one
physical allocation.


When a texture and buffer declaration share one pass ID, their execution kinds
must agree: GRAPHICS can be paired with GRAPHICS, and COMPUTE with COMPUTE.
Transfer operations must use their own pass ID so the recorder has an
unambiguous operation boundary and can order transfer and render work through
ordinary graph dependencies.


For buffer bindings, `PassContext.bufferInput(name).access()` and
`bufferOutput(name).access()` expose the common `BufferResourceAccess`
contract when the native allocation supports upload/copy operations. Fabric
and NeoForge RenderPearl buffer wrappers implement this interface, so
`write` and `copyTo` called by a native pass recorder append to the active
unified command batch. Other backend-specific buffer operations remain the
responsibility of that loader's native pass recorder.


Texture pass bindings expose `view()`, which unwraps Shandy-owned transient
texture resources through the common `TextureResourceAccess` contract and
returns externally supplied native views unchanged. In Fabric/NeoForge
recorders this value can be cast to `GpuTextureView`; the descriptor continues
to provide format, dimensions, samples, usage, and ownership metadata.


When a backend exposes its native buffer handle, a binding also provides
`nativeBuffer()` through the optional `NativeBufferResourceAccess` contract.
Fabric and NeoForge return the underlying RenderPearl `GpuBuffer` as an opaque
object, which a loader-side recorder can cast when creating native vertex,
index, uniform, or indirect bindings. Backends that do not expose native
handles reject this accessor while retaining the portable upload/copy API.


### Shader binding resolution against graph slots

The common `ShaderBindingResolver` now resolves a `ShaderBindingLayout`
against the currently bound `UnifiedRenderGraphExecutor.PassContext`. It
matches binding names to typed graph slot names and validates pass-stage
visibility, sampled/storage access intent, texture format and usage, buffer
usage, and minimum buffer binding size before a loader recorder attempts
native binding. Storage read/write declarations resolve to the appropriate
SSA input and output versions; read-write declarations require both versions.
Sampler objects are supplied separately because samplers are not graph-owned
texture or buffer resources.

The result is an immutable ordered list of resolved declarations and borrowed
graph resources. This is a validation/resolution layer, not a native bind
group: RenderPearl pipeline layout compilation, resource binding commands,
sampler/texture pairing, and storage bindings remain backend integration work.


### RenderPearl shader binding adapter

Both loader facades now expose matching
`configurePipelineBindings(builder, layout)` and
`bindShaderResources(pass, resolved, sampler)` methods. The layout adapter
maps common uniform-buffer declarations to RenderPearl uniform buffers and
sampled-texture declarations to combined image samplers. Binding groups and
binding indices must be contiguous because the current RenderPearl layout
builder assigns locations by declaration order.

At pass-recording time, `ShaderBindingResolver.resolve(...)` validates the
common graph slots first. The loader binding adapter then applies sampled
texture views with the supplied sampler and uniform-buffer slices by binding
name. This is actual pipeline-layout construction and per-pass resource
binding for that supported subset, not merely metadata.

The automatic RenderPearl pipeline-binding adapter deliberately rejects storage buffers, storage textures, and
standalone sampler bindings. The low-level Vulkan descriptor-pool facade can write storage-image descriptors, but graph-resource-to-descriptor binding is not yet integrated. RenderPearl's public pipeline/pass surface used
by this target does not expose those declarations as independently bindable
resources. A sampled texture therefore uses a caller-supplied combined-image
sampler. Native compute pipeline compilation/dispatch and storage access remain
unimplemented; the common descriptors and resolver do not imply backend
support for those features.


A graphics recorder can use the supported subset as follows (the native
pipeline still needs to be compiled for the render-pass layout being used):

```java
var bindings = new ShaderBindingLayout(List.of(
    ShaderBindingLayout.Binding.sampledTexture(
        "scene_color", 0, 0, Set.of(RenderResourceDescriptor.Format.RGBA8),
        Set.of(ShaderStage.FRAGMENT)),
    ShaderBindingLayout.Binding.uniformBuffer(
        "frame_data", 0, 1, 64,
        Set.of(ShaderStage.VERTEX, ShaderStage.FRAGMENT))
));

RenderPipeline.Builder pipelineBuilder = RenderPipeline.builder()
    .withLocation(pipelineId)
    .withVertexShader(vertexShaderId)
    .withFragmentShader(fragmentShaderId)
    .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
    .withColorTargetState(ColorTargetState.DEFAULT);

FabricRenderGraphs.configurePipelineBindings(pipelineBuilder, bindings);
RenderPipeline pipeline = pipelineBuilder.build();

// Inside the pass recorder, after creating the RenderPass:
var resolved = ShaderBindingResolver.resolve(bindings, context, Map.of());
FabricRenderGraphs.bindShaderResources(renderPass, resolved, linearSampler);
```

The equivalent NeoForge calls are named identically on
`NeoForgeRenderGraphs`. Graph input slot names must match shader binding
names (`scene_color` and `frame_data` above). For NeoForge, replace the
facade class only; the common layout and resolver remain unchanged.


### Native whole-buffer transfer passes

A standalone buffer pass with `PassKind.TRANSFER` is now executed by the
Fabric and NeoForge unified graph adapters without requiring a custom pass
recorder. The currently supported operation is one copy between exactly one
`COPY_SOURCE` input and one `COPY_DESTINATION` output. By default, the full
buffers are copied and their declared byte sizes must match. A pass may instead
declare a `TransferRegion(sourceOffset, destinationOffset, length)` to copy a
bounded byte range. The graph compiler validates both ranges with overflow-safe
bounds checks. The executor records the copy through the resolved
`BufferResourceAccess`; the Minecraft adapters append it to the active shared
RenderPearl command encoder and submit it together with the rest of the graph.

Transfer passes must use their own pass IDs rather than sharing an ID with a
graphics or compute pass. Subrange copies and multi-buffer transfer passes are
not supported yet. A graph callback is invoked for graphics and compute passes, and for transfer
passes that do not match the automatic single-source/single-destination copy
shape. Matching transfer passes are recorded automatically. Compute passes
still require a backend implementation and are not executed by the stock
Minecraft adapter.


### Compute dispatch geometry

The common API now resolves a logical workload extent into a validated dispatch
geometry through `ComputePipelineDescriptor.dispatchFor(extent, limits)`.
The result contains the original logical extent, declared local workgroup size,
and rounded-up workgroup counts. For example, a logical extent of
`(17, 9, 3)` with a local size of `(8, 4, 2)` resolves to `(3, 3, 2)`
workgroups. Shaders must guard invocations against the original logical extent
because the final workgroup can contain excess lanes.

`ComputeLimits` represents limits queried from the active device: per-axis
local sizes, total local invocations, and per-axis dispatch counts. The planner
rejects workgroup or dispatch geometry that exceeds those limits before native
command recording. `conservativeDefaults()` is only a planning/test baseline;
it is not evidence of device support and must not replace backend limit queries.

This closes the common dispatch-sizing and validation gap only. Fabric and NeoForge expose a Vulkan-only low-level path for caller-supplied SPIR-V pipeline creation, descriptor-set binding, and dispatch recording through RenderPearl's device-owned command encoder when graphics and compute share a queue family. The unified graph executor now derives and records native buffer barriers for supported producer/consumer dependencies; graph transfer copies use ordered native Vulkan command buffers so transfer-write barriers follow the copy. Descriptor sets track successful writes per binding and reject dispatch while incomplete. Descriptor-owned resource leases are tracked per binding: a successful rewrite replaces and releases that binding's previous lease, while a raw-resource rewrite clears it. Current leases remain retained until the descriptor set is actually freed after its in-flight dispatch references drain. The low-level compute path is not yet integrated end-to-end with `ComputePipelineRuntime` or automatic graph binding. Texture/image transitions, queue-family ownership transfers, and full in-game GPU verification remain incomplete. The Minecraft backend therefore still does not advertise `COMPUTE_PASSES` or `STORAGE_RESOURCES`.


### Compute source validation and pipeline lifetime

`ComputePipelinePreparer.prepare(descriptor, source)` now combines compute-stage
source lookup, recursive include expansion, and validation of the GLSL
`layout(...) in;` local-size declaration against the descriptor. The initial
validator requires explicit positive integer literals for
`local_size_x`, `local_size_y`, and `local_size_z`. It ignores comments,
rejects duplicate/missing dimensions, and fails closed on macro expressions
and specialization-ID forms rather than assuming their resolved values.
Compiler reflection or a macro-aware frontend is needed before those forms can
be accepted safely.

`ComputePipelineRuntime` now owns an empty-to-populated pipeline cache,
newest-request-wins asynchronous publication, source-generation leases, and
dispatch-time pipeline leases. A failed preprocessing or local-size validation
does not replace the currently published pipeline. Retired pipelines are
disposed only after outstanding dispatch scopes release their leases.

### Optional native compute execution provider

`ComputeExecutionBackend` defines the optional native-provider boundary:

- `limits()` must return limits queried from the active GPU.
- `compile(...)` compiles the already-prepared compute stage.
- `beginBatch()` creates a command-recording batch.
- `Batch.dispatch(...)` records dispatches without submitting.
- `Batch.memoryBarrier(...)` records explicit resource visibility barriers.
- `Batch.submit()` returns a completion stage that resolves only after GPU
  execution has finished using the pipeline and bound resources.
- Closing an unsubmitted batch discards its recorded work.

A compute runtime constructed with this provider exposes
`beginExecution()`. Its execution scope resolves graph bindings through
`ShaderBindingResolver`, calculates device-limit-checked dispatch geometry,
and records dispatches into the same batch. It rejects non-COMPUTE graph passes.
The pipeline lease remains alive until the backend's GPU-completion stage
finishes, not merely until CPU-side command submission.

When dispatches use resources resolved from `UnifiedRenderGraphExecutor.executeScoped`,
pass that returned scope to `ExecutionScope.submit(graphScope)`. The compute
runtime then retains both the compute pipeline lease and every graph resource
lease until the backend completion stage settles (successfully or exceptionally),
and closes the graph scope automatically. Do not close that graph scope
immediately after queue submission: GPU work may still be reading or writing
those resources. The no-argument `submit()` overload is for batches whose
resources are owned independently of a unified graph scope.

This is a real, testable common execution contract and lifecycle integration,
but it is not itself a complete compute graph implementation. Fabric and NeoForge provide a constrained Vulkan-only path for native SPIR-V compute pipeline creation, uniform/storage-buffer and sampled/storage-image/sampler descriptor writes, and dispatch recording on a shared graphics/compute queue family. Pipeline and descriptor-set objects are retained through RenderPearl's submission destruction queue. Descriptor sets track completeness and refuse dispatch until every declared binding has been written. Resource leases transferred to descriptor bindings are owned per binding. A successful replacement releases the previous lease only after the native descriptor update succeeds; a raw-resource write clears that binding's lease. Remaining leases are released after native set destruction, which in-flight dispatch references defer until the completion callback releases them. Storage images are allocated with a Shandy-only usage marker translated to `VK_IMAGE_USAGE_STORAGE_BIT`; native image creation is the final format/usage compatibility check. This low-level path is not yet an implementation of `ComputeExecutionBackend`: it does not integrate `ComputePipelineRuntime` end-to-end or automatically bind graph resources. `BufferBarrierPlanner` and `TextureBarrierPlanner` derive graph dependencies, and Fabric/NeoForge record the supported native buffer/image barriers. Queue-family ownership transfer and external initial image layout declarations remain outstanding. The Minecraft backend continues not to advertise `COMPUTE_PASSES` or `STORAGE_RESOURCES`; no in-game GPU correctness or performance claim is made.


### Minecraft 26.4 Vulkan compute integration status

Fabric and NeoForge now have a client-side Mixin bridge that can identify
whether the active RenderPearl backend is a VulkanDevice. This is device
discovery only: neither loader advertises compute or storage capability, and
the existing fullscreen command batch does not expose the synchronization
state required to safely submit independent compute work.

The native integration constraints, required synchronization model, and
implementation sequence are tracked in [VULKAN_COMPUTE.md](VULKAN_COMPUTE.md).
In particular, do not treat queue submission as GPU completion, do not submit
to a queue shared with RenderPearl without coordinated host synchronization,
and do not release graph or pipeline leases until GPU completion is confirmed.


### Buffer memory dependency planning

`BufferBarrierPlanner` derives backend-neutral barriers for graph-produced buffer versions consumed by later passes. It currently models compute storage writes, transfer writes, and uniform, storage, vertex, index, indirect, and copy-source reads. Version-zero resources are externally seeded and require importer-managed synchronization. `UnifiedRenderGraphRuntime.PreparedGraph.bufferBarrierPlan()` and `AllocatedGraph.bufferBarrierPlan()` expose the plan generated against the merged unified pass order. Native Vulkan barrier command recording and texture/image layout transitions are not yet connected to this plan.
