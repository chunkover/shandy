# Vulkan Compute Backend Integration

## Status

Fabric and NeoForge expose a narrowly scoped RenderPearl bridge. Native storage-buffer allocation is supported on the active Vulkan backend through a Shandy-only usage marker translated to `VK_BUFFER_USAGE_STORAGE_BUFFER_BIT`. Both loaders can now create and destroy native Vulkan descriptor-set layouts from `ShaderBindingLayout`, mapping uniform/storage buffers, sampled/storage images, samplers, and shader-stage visibility. They can also create descriptor pools sized from the selected group's descriptor counts, allocate individual descriptor sets, and free those sets. Pools retain their layout dependency and refuse to close while allocated sets remain alive. Uniform/storage buffer, sampled-image, storage-image, and sampler descriptor writes are supported for native Vulkan resources. Buffer writes validate binding kind, usage, minimum size, and range; they bind from offset zero. Sampled-image writes validate Vulkan device identity, texture usage, open lifetime, and declared format. Storage-image writes require a Shandy-marked Vulkan storage texture, validate device identity, open lifetime, and declared format, and use `VK_IMAGE_LAYOUT_GENERAL`. The texture allocator supports RGBA8 and RGBA16F storage images only on the active Vulkan backend; native image creation rejects unsupported format/usage combinations. Sampler writes validate device identity and open lifetime. A backend-neutral buffer barrier planner derives write-to-read dependencies from the SSA buffer graph and exposes them through the unified prepared/allocated graph. Fabric and NeoForge now translate those dependencies into native `VkBufferMemoryBarrier` commands before consumer passes in the shared RenderPearl graphics submission. The native path validates buffer device identity and handles graph transfer copies in ordered Vulkan command buffers. Compute-stage barriers still require a shared graphics/compute queue family. External version-zero resources remain the importer's synchronization responsibility; queue-family ownership transfers and external version-zero image initial-layout declarations are not implemented. ``TextureBarrierPlanner` computes backend-neutral image stage/access/layout dependencies, including the initial `UNDEFINED` → `GENERAL` transition before a compute pass first writes a new storage image. Fabric/NeoForge record native `VkImageMemoryBarrier` commands for graph-produced texture versions before their producer/consumer passes. Caller-supplied SPIR-V compute-pipeline creation and dispatch recording are available on Vulkan devices whose graphics and compute queues share a family. `COMPUTE_PASSES` and the broader `STORAGE_RESOURCES` capability remain unadvertised.

The implementation must remain unavailable when Minecraft selected its OpenGL fallback. Minecraft 26.4 uses Vulkan by default but can still fall back to OpenGL on systems that do not meet the Vulkan requirement.

## Confirmed RenderPearl surface

The Minecraft 26.4 RenderPearl API exposes the following useful entry points on VulkanDevice:

- vkDevice() for the active LWJGL logical device;
- computeQueue(), graphicsQueue(), and transferQueue();
- vma() for the device's VMA allocator;
- getDeviceInfo() for RenderPearl's device information;
- createCommandEncoder() for RenderPearl-managed graphics/transfer command recording.

VulkanQueue exposes its VkQueue and queue-family index. Its beginSubmit() API provides a RenderPearl-owned queue submission builder. VulkanCommandPool can allocate command buffers for a supplied queue. VulkanGpuBuffer exposes its native vkBuffer() handle. Its normal RenderPearl usage contract does not include storage buffers; Shandy adds that Vulkan usage only for explicitly marked allocations.

These APIs are enough to discover the Vulkan device and inspect queue topology. The native descriptor-set-layout slice uses `vkCreateDescriptorSetLayout` and `vkDestroyDescriptorSetLayout` directly against the active `VulkanDevice`; it groups bindings by the requested descriptor-set index and rejects use after a device switch. The descriptor-pool slice uses `vkCreateDescriptorPool`, `vkAllocateDescriptorSets`, `vkFreeDescriptorSets`, and `vkDestroyDescriptorPool`. Pool capacities are derived from the selected layout and the configured maximum set count. It can write uniform/storage buffer descriptors through `vkUpdateDescriptorSets`, using the public `VulkanGpuBuffer.vkBuffer()` handle. Sampled-image and sampler descriptors are also writable using `VulkanGpuTextureView.vkImageView()` and `VulkanGpuSampler.vkSampler()`. The image and sampler adapters verify owning-device identity through narrow Mixin accessors. Storage-image descriptor writes and storage-image allocation are available through the low-level Vulkan facade. Automatic graph-resource descriptor binding remains unavailable. Graph-derived buffer barriers are recorded automatically for supported unified-graph producer/consumer dependencies on Vulkan. Compute dispatch recording is available through the RenderPearl-owned command encoder when graphics and compute use the same queue family. Both loaders can also create native compute pipelines from caller-supplied SPIR-V; this creates the shader module, pipeline layout, and compute pipeline transactionally, then releases the temporary shader module. Descriptor-set layouts are retained for the pipeline lifetime and cannot be closed while the pipeline exists. These pieces are not, by themselves, a complete compute integration.

## Native descriptor write API

The Fabric and NeoForge facades expose matching methods for native Vulkan
descriptor resources. A descriptor group is created from the common
`ShaderBindingLayout`, then a pool allocates sets for that layout:

```java
var layout = FabricRenderGraphs.createVulkanDescriptorSetLayout(bindingLayout, 0);
var pool = FabricRenderGraphs.createVulkanDescriptorPool(layout, 4);
var set = pool.allocateSet();

FabricRenderGraphs.writeVulkanBufferDescriptor(pool, set, 0, uniformBuffer, uniformBuffer.size());
FabricRenderGraphs.writeVulkanSampledImageDescriptor(pool, set, 1, textureView);
FabricRenderGraphs.writeVulkanStorageImageDescriptor(pool, set, 3, storageImageView);
FabricRenderGraphs.writeVulkanSamplerDescriptor(pool, set, 2, sampler);
```

The NeoForge facade uses the same calls with `NeoForgeRenderGraphs` and
`NeoForgeVulkanDescriptorPool`. The sample is illustrative: the binding
numbers and resource kinds must exactly match the selected group in the
`ShaderBindingLayout`.

A storage image can be allocated on the active Vulkan device with the
Shandy-only marker and then viewed normally:

```java
GpuTexture storageTexture = device.createTexture(
    "example storage image",
    VulkanStorageTextureUsage.MARKER,
    GpuFormat.RGBA16_FLOAT,
    width, height, 1, 1
);
GpuTextureView storageImageView = device.createTextureView(storageTexture);
```

The marker is translated to `VK_IMAGE_USAGE_STORAGE_BIT` by the loader's
Vulkan-only mixin. The current adapter supports RGBA8 and RGBA16F storage
images; depth storage images and OpenGL fallback are rejected. Keep both the
texture and its view alive until GPU work has completed.

Buffer descriptors currently bind the full buffer from offset zero (with an
explicit range), avoiding dynamic-offset and non-zero-offset alignment
ambiguity. Sampled images and samplers are separate Vulkan descriptor types;
the sampler is not implicitly combined with the image. The write methods
reject foreign-device resources, closed resources, incompatible usages, and
formats not accepted by the binding declaration. Descriptor sets must be
closed before their pool, and pools before their layout. Keep every referenced
GPU resource alive until submitted GPU work has completed; descriptor writes
do not establish that lifetime automatically.

The descriptor write methods populate descriptor sets. The separate
`recordVulkanComputeDispatch` API binds a supplied compute pipeline and its
descriptor sets into a command buffer and records dispatch. Graph-resolved
buffer and texture writes acquire independent resource leases owned by the
corresponding descriptor binding. A successful rewrite replaces that binding's
lease; a raw-resource rewrite clears it. Samplers supplied as `ResourceLease`
are also retained, while raw native samplers remain caller-owned. These leases
are released only when the descriptor set is actually freed, after in-flight
dispatch references drain. This low-level path still does not integrate the
common `ComputePipelineRuntime`.

## Buffer memory dependency planning

`BufferBarrierPlanner.plan(compiledBufferGraph)` derives barriers between graph-produced buffer versions and their consumers. It currently covers compute storage writes, transfer writes, and consumers declared as storage, uniform, vertex, index, indirect, or copy-source reads. Version-zero imported resources have no graph producer state, so their importers remain responsible for external synchronization. The plan is backend-neutral and can be inspected before allocation; `UnifiedRenderGraphRuntime.PreparedGraph.bufferBarrierPlan()` and the corresponding allocated-graph accessor return the plan derived from the merged unified pass schedule. Fabric and NeoForge record supported native Vulkan `VkBufferMemoryBarrier` and `VkImageMemoryBarrier` commands from these plans in the unified graph submission. Texture plans include initial storage-image layout transitions and track layouts across ordered consumers. Queue ownership transfers and external version-zero image initial-layout declarations remain importer responsibilities.

## Compute dispatch recording

Both loader facades expose a matching `recordVulkanComputeDispatch` method. It requires the active frontend `GpuDevice`, its own `CommandEncoder`, the compute pipeline, and descriptor sets ordered by set index:

```java
CommandEncoder encoder = device.createCommandEncoder();
FabricRenderGraphs.recordVulkanComputeDispatch(
    device, encoder, computePipeline, List.of(set0), groupsX, groupsY, groupsZ);
// Record any additional work using this encoder, then submit once.
encoder.submit();
```

The dispatch is recorded into a transient command buffer from RenderPearl's device-owned `VulkanCommandEncoder`; `execute` appends it to that encoder's submission. The facade only enables this route when graphics and compute queue-family indices match, and verifies the frontend encoder identity and every descriptor set's device/layout ownership before allocating the command buffer. All CPU-side validation is completed before command-buffer allocation. This API does not submit independently and must not be followed by a competing Vulkan queue submission. Pipeline and descriptor-set retirement is attached to RenderPearl's submission completion queue. At the common runtime layer, GPU completion callbacks may run on a backend-selected thread: graph-scope and pipeline-lease cleanup is therefore routed through the configured disposal dispatcher, and the returned completion stage does not settle until that cleanup task has run. A rejected disposal dispatch intentionally leaves leases retained rather than releasing render-thread-owned resources from an unknown thread. Descriptor sets retain leases for graph-resolved buffers and textures, and release them only when the completion callback allows the native set to be freed. Raw native resources and raw samplers remain caller-owned. A multi-binding `writeResolvedBindings(...)` operation invalidates set completeness before its first write; if any binding update fails, the set remains non-dispatchable until a later complete rewrite succeeds. This prevents a partially replaced set from being dispatched with a mixture of generations. Unified graph execution inserts native buffer barriers for supported graph-derived dependencies. Standalone dispatch calls outside the unified graph still require caller-managed synchronization.

## Shared RenderPearl command encoder path

The existing MinecraftFullscreenPass.Batch owns the stable frontend
CommandEncoder created by FrontendGpuDevice and submits it through RenderPearl.
The frontend device delegates to the VulkanDevice-owned VulkanCommandEncoder.
A client-side Mixin accessor now provides typed access to that backend encoder.
The RenderPearl VulkanCommandEncoder exposes allocateAndBeginTransientCommandBuffer,
execute, waitSemaphore, signalSemaphore, and createFence. This is a potential
integration point for recording native commands into RenderPearl's own
submission rather than creating a competing submission.

The bridge is not yet wired into dispatch. Before using it, Shandy must verify
the encoder's command-pool queue family and the exact lifecycle of command
buffers allocated through allocateAndBeginTransientCommandBuffer. A graphics
queue-family command buffer can contain compute commands only when that family
supports compute; the reported topology allows the runtime to identify whether
the graphics and compute roles share a family. If they do not, the implementation
needs a distinct compute-family command pool and explicit semaphore ordering
before graphics can consume its results. A shared queue also requires correct
host-side queue synchronization; a separate queue handle does not remove the
need for GPU ordering.

RenderPearl's GpuFence API provides awaitCompletion(timeoutNs), so a completion
bridge may be built around the encoder's own fence. Its exact placement relative
to command recording and submit, plus safe non-blocking completion observation,
must be verified before graph and pipeline leases are released. A CPU-side
"submit returned" event is not sufficient.

Until these checks and runtime tests are complete, do not issue independent
vkQueueSubmit calls or VulkanQueue.beginSubmit() from Shandy, and do not claim
native compute execution.

## Compute source validation

The common compute local-size validator now resolves object-like integer macros
that are defined before the compute local-size layout declaration. It supports nested
macro references, parentheses, unary signs, checked arithmetic, bitwise AND/OR/XOR,
bitwise complement, 32-bit-bounded shift counts, continued preprocessor definitions,
decimal/octal/hexadecimal
integer literals, and the GLSL unsigned
integer suffix. The resolved values must be positive 32-bit integers and must
match the ComputePipelineDescriptor.

Function-like macros, recursive or undefined macros, specialization IDs,
conditional-preprocessor evaluation, and compiler-specific expressions are
still rejected. This is a narrow source-validation step, not macro expansion
for a full GLSL compiler and not SPIR-V generation. A native provider must
still compile and reflect the shader before creating a Vulkan pipeline.

## Required provider design

A stock provider must satisfy all of these conditions before the loader backend advertises compute or storage capabilities:

1. **Device identity** — every pipeline, queue, descriptor, buffer, image, command pool, and command encoder belongs to the same active VulkanDevice. A device replacement or resource epoch change invalidates the provider.
2. **Queue topology** — inspect the graphics and compute queue handles and family indices. Do not assume that the compute queue is independent, or that it supports graphics operations.
3. **Queue submission serialization** — coordinate host access with RenderPearl when the queue handle is shared. A private lock that Minecraft does not share is not sufficient.
4. **GPU ordering** — establish explicit semaphore dependencies between RenderPearl graphics work and compute work. Queue-family ownership changes must be recorded when required by the resource sharing mode.
5. **Completion** — return a CompletionStage<Void> that settles only after a Vulkan fence or equivalent completion signal confirms the GPU has finished using every bound pipeline and resource. Queue submission alone does not meet the common ComputeExecutionBackend contract.
6. **Shader compilation** — produce validated SPIR-V for the selected device. The current .csh preprocessor and local-size validator only prepare and validate source text; they are not a GLSL-to-SPIR-V compiler.
7. **Pipeline and descriptors** — create and retire compute shader modules, descriptor-set layouts, descriptor pools/sets, pipeline layouts, and compute pipelines transactionally.
8. **Storage allocations** — allocate buffers and images with the Vulkan storage usage flags and memory properties required by the binding layout. Shandy allocates storage buffers and RGBA8/RGBA16F storage images on Vulkan through private usage markers translated by narrow RenderPearl Mixin hooks. The descriptor-pool facade can write storage-buffer and storage-image descriptors; graph-driven binding and completion-aware retention of referenced resources remain outstanding.
9. **Remaining barriers** — graph-derived buffer barriers and texture/image layout transitions are recorded on the graphics queue. Add queue-family ownership transfers and external-resource initial-layout declarations.
10. **Failure handling** — if recording or submission fails, discard unsubmitted work and keep all leases alive until any already-submitted work has completed or been safely retired.

## Implementation sequence

The native implementation should proceed in independently verifiable slices:

1. **Queue and device diagnostics** — expose immutable device identity and queue topology from the loader bridge; validate that the active backend is still the same device at every use.
2. **Submission interop** — establish a tested way to order compute work with the current RenderPearl encoder, including the shared-queue case. This is the critical blocker; do not substitute waitIdle() as a per-frame synchronization strategy.
3. **Storage resources and descriptors** — extend the Vulkan-only storage-buffer allocation and descriptor-set slices with storage-image allocation and writes, command-buffer set binding, and explicit device/epoch ownership. Descriptor layouts must outlive every set allocated from them. The current compute-pipeline slice accepts caller-provided SPIR-V and retains its descriptor layouts, but does not bind or dispatch.
4. **SPIR-V and compute pipeline compilation** — compile or load SPIR-V, reflect/validate bindings and local size, and create native compute pipelines. Native pipeline creation from supplied SPIR-V and basic dispatch recording are implemented. GLSL compilation, SPIR-V reflection, automatic local-size/dispatch validation, and GPU completion tracking remain outstanding.
5. **Dispatch and barriers** — low-level dispatch and graph-derived buffer barriers are recorded in the RenderPearl submission. Integrate them with `ComputePipelineRuntime`, then attach GPU-completion tracking to every pipeline and descriptor-referenced resource lease.
6. **Capability publication** — advertise compute/storage only after the complete path passes runtime tests on Vulkan. OpenGL fallback remains unsupported until it has its own provider.

## Verification requirements

Build checks are necessary but do not establish native GPU correctness. The provider requires an in-game Vulkan test that:

- confirms the detected device is the same device used by RenderPearl;
- records graphics -> compute -> graphics dependencies without validation layer errors;
- writes and reads a storage buffer and storage image with explicit barriers;
- verifies results through a controlled readback path;
- reloads/replaces pipelines while work is in flight and proves leases are retained through GPU completion;
- closes/recreates the backend and proves stale device resources are rejected;
- confirms the OpenGL fallback reports no compute capability.

Until those checks pass, compute graph declarations and the common execution contract remain available for other backends, but Fabric and NeoForge must continue to reject native compute/storage graph allocation.


## Queue topology diagnostics implemented

The common runtime now contains an immutable `VulkanQueueTopology` value.
Both `FabricRenderGraphs.activeVulkanQueueTopology()` and
`NeoForgeRenderGraphs.activeVulkanQueueTopology()` expose it on the render
thread when Minecraft is using RenderPearl's Vulkan backend.

The snapshot reports:

- graphics, compute, and transfer queue-family indexes;
- whether each pair of roles shares the exact same native queue handle;
- whether each pair belongs to the same queue family;
- whether compute has a distinct queue handle or a distinct queue family.

Queue-handle equality is determined from LWJGL's native pointer address, not
Java wrapper-object identity. An empty result means the active RenderPearl
backend is not Vulkan.

This API is deliberately diagnostic. It does not expose raw queue handles,
submit work, coordinate queue access with RenderPearl, or advertise compute
capability. In particular, a distinct compute queue handle does not prove
that independent submission is safe: host synchronization and GPU ordering
with RenderPearl still have to be established.


## Descriptor set mutation during dispatch

Descriptor sets are treated as immutable while any recorded dispatch retains
them. Fabric and NeoForge reject writes to buffer, sampled-image, storage-image,
or sampler bindings until every in-flight dispatch reference has retired. This
avoids updating a descriptor set that may already be consumed by submitted GPU
work. Build a replacement set when bindings need to change, then retire the old
set through its normal dispatch-aware lifetime.

Dispatch retirement attempts to release every retained descriptor set even if
one cleanup operation throws, and then releases the pipeline reference. Both
runtime exceptions and errors are preserved with later cleanup failures
suppressed.

### RenderPearl dispatch-retirement callback thread

The Minecraft 26.4 RenderPearl implementation was inspected directly. Its
`VulkanCommandEncoder.submit()` waits for the relevant submit-semaphore value
with `vkWaitSemaphores`, then calls `destroyQueue.rotate()` synchronously
before returning. `DestructionQueue.rotate()` invokes each queued
`Destroyable.destroy()` callback inline on the thread that called
`rotate()`; it does not dispatch callbacks to a GPU worker thread. During
encoder shutdown, `VulkanCommandEncoder.destroy()` waits for the graphics
queue to become idle and then drains the same destruction queue inline.

Consequently, dispatch retirement is **submission-thread retirement after
GPU completion**, not a Vulkan-driver completion callback. Shandy's
`RenderSystem.assertOnRenderThread()` in the retirement path is an intentional
guard: the caller that submits or destroys the RenderPearl encoder must be the
Minecraft render thread. The RenderPearl methods inspected do not themselves
enforce that thread-affinity contract, so Shandy must not remove its guard or
assume that arbitrary callers are safe. A future change to asynchronous
completion delivery would require a separately verified render-thread
handoff before releasing descriptor, pipeline, or graph leases.

This source inspection resolves the callback execution mechanism, but it is
not a substitute for an in-game test of the complete dispatch lifetime on
both Fabric and NeoForge.


## Descriptor-owned resource leases

The Vulkan descriptor pools also accept Shandy `ResourceLease<?>` values for
buffer, sampled-image, storage-image, and sampler writes. These overloads
transfer ownership of the lease to the descriptor set after the native
descriptor update succeeds. The descriptor set releases those leases only after
its native set has been freed; if a dispatch is in flight, freeing is deferred
until RenderPearl retires that dispatch.

Use these overloads when the bound resource comes from a Shandy
`ResourceRegistry` allocation. Keep using the raw RenderPearl-object overloads
only when the caller independently guarantees that the native resource remains
alive until all submitted GPU work has completed. A failed descriptor write
does not transfer ownership, so the caller remains responsible for closing
that lease.

A descriptor set is the lifetime owner for its bound leases. When replacing
bindings, allocate and populate a new set, then close the old set; its leases
will be released after its last dispatch retires.


For Shandy-managed graph allocations, the lease overloads unwrap the backend
resource's native view through `NativeBufferResourceAccess` or
`TextureResourceAccess`; callers do not need to extract or retain the underlying
RenderPearl object themselves. This keeps the graph allocation registered and
alive for as long as the descriptor set may reference it.

## Populating descriptor sets from graph bindings

After a unified graph pass has been resolved with
`ShaderBindingResolver.resolve(...)`, the loader facade can populate a
Vulkan descriptor set directly:

```java
var resolved = ShaderBindingResolver.resolve(bindingLayout, passContext, samplers);
FabricRenderGraphs.writeVulkanResolvedDescriptors(pool, set, resolved);
```

The NeoForge facade exposes the same method. Uniform and storage buffer
ranges use the full logical buffer size; sampled and storage textures are
unwrapped to their native Vulkan views; sampler bindings require native
RenderPearl samplers. The descriptor set layout's declarations determine the
binding numbers and descriptor kinds.

This convenience path writes native descriptors but does not take ownership
of graph leases. Keep the unified graph execution scope alive until the GPU
submission has completed. The compute runtime's graph-aware submit path can
own that scope through its completion stage. For resources not managed by a
graph scope, use the descriptor-pool lease overloads so the set retains those
leases through dispatch retirement.

A single Vulkan descriptor cannot represent distinct input and output
allocations for a `READ_WRITE` storage binding. The helper therefore accepts
that access mode only when both SSA versions resolve to the same native
allocation; otherwise it rejects the binding rather than silently binding
only one side. Read-only and write-only storage bindings resolve their
corresponding graph input or output respectively.

## Dispatching directly from a unified graph pass

Fabric and NeoForge expose `recordVulkanComputePass(...)` to connect graph
binding resolution, descriptor writes, and native dispatch in one call from a
unified graph pass recorder:

```java
FabricRenderGraphs.execute(allocatedGraph, textureResolver, bufferResolver,
    (device, encoder, pass) -> {
        if (pass.pass().id().equals("example:compute")) {
            FabricRenderGraphs.recordVulkanComputePass(
                device, encoder, computePipeline, bindingLayout, pass,
                samplers, descriptorPools, descriptorSets, groupsX, groupsY, groupsZ);
        }
    });
```

The helper resolves the pass against `ShaderBindingLayout`, populates each
descriptor set group from its matching pool, then records the compute dispatch.
Descriptor sets must be supplied in the same contiguous group order used to
create the compute pipeline. The graph executor transfers its resource leases
to RenderPearl's submission-retirement queue on Vulkan, so transient graph
allocations remain alive until the GPU has completed the submission. If
recording or submission fails, the transferred leases are released on the
failure path. This lifetime guarantee applies to the native Vulkan graph
executor; it is not a general GPU fence API for arbitrary external submissions.

The helper does not infer dispatch dimensions. The caller remains responsible
for choosing workgroup counts that cover the intended workload and for declaring
all resource dependencies in the graph so the barrier planner can order access.

## Submission-scoped descriptor set allocation

The graph facade also provides an overload of
`recordVulkanComputePass(...)` that accepts descriptor pools without explicit
descriptor sets. It allocates one set per pipeline group, writes the current
pass bindings, records the dispatch, and then requests closure of those sets.
The compute pipeline's dispatch-retirement references defer native set freeing
until the GPU submission completes. This allows callers to reuse a bounded
descriptor pool across frames without attempting to update a set that is still
in flight.

The overload allocates fresh sets per dispatch rather than caching descriptor
contents. This is intentional: graph resource identities and transient aliases
may change between executions. Pool capacity should still be sized for expected in-flight dispatches, but the root pool automatically creates overflow native pools when either its configured set count is reached or Vulkan reports `VK_ERROR_OUT_OF_POOL_MEMORY` / `VK_ERROR_FRAGMENTED_POOL`. The family grows in fixed-size native-pool increments; monitor `poolCount()` and `allocatedSetCount()` if an application needs to apply its own resource budget.

## Device compute limits

Shandy captures the selected RenderPearl physical device's compute limits during
Vulkan device construction. The values are copied immediately, so they do not
depend on the lifetime of RenderPearl's temporary physical-device wrapper.

Loader entry points expose the queried values through
`FabricRenderGraphs.activeVulkanComputeLimits()` and
`NeoForgeRenderGraphs.activeVulkanComputeLimits()`. The result is empty when
Vulkan is not the active backend. It includes per-axis maximum workgroup size,
maximum invocations per workgroup, and per-axis maximum workgroup dispatch
count. Native dispatch recording rejects zero, negative, or over-limit group
counts before retaining resources or recording commands.

These limits are queried device properties, not conservative defaults. They
do not by themselves advertise Shandy compute capability or prove successful
GPU execution; compute capability flags remain disabled pending end-to-end
runtime verification.

### Descriptor-owned graph resource leases

When `writeResolvedBindings(...)` populates a descriptor set from a unified graph pass, Shandy now acquires independent leases for each graph-backed buffer and texture descriptor and transfers those leases to the descriptor set. Closing the graph execution scope therefore does not retire a resource still referenced by an allocated descriptor set. When a dispatch references the set, set closure is deferred until the dispatch retirement callback runs after submission completion; only then are the descriptor's resource leases released. This applies to graph-backed buffers and textures. Samplers supplied as raw native values and resources written through the non-lease overloads remain caller-owned; callers can instead supply a `ResourceLease` for a sampler or use the explicit lease-taking descriptor write overloads.

### Descriptor pool growth

A descriptor pool created through `createVulkanDescriptorPool(layout, initialCapacity)` now acts as the root of a pool family. `allocateSet()` first uses its native pool, then transparently creates additional native pools of the same layout and capacity when needed. Sets allocated from overflow pools remain valid with the original root pool's descriptor-write APIs and dispatch APIs. `allocatedSetCount()` reports the aggregate live set count across the family, and `poolCount()` reports the number of native pools. Close all sets (including in-flight sets whose retirement has not completed) before closing the root pool; closing the root destroys all overflow pools and releases the retained layout references. Capacity is per native pool, not a hard family-wide maximum.

### Descriptor completeness validation

Descriptor sets track which declared bindings have been written. `SetHandle.isComplete()` exposes the current state, and dispatch retention rejects a set until every binding in its descriptor-set layout has been populated. Rewriting an existing binding is allowed while the set is not in flight; updating a set referenced by an in-flight dispatch remains prohibited. This catches missing resource writes before native dispatch recording instead of relying on Vulkan validation output.
### Completion cleanup dispatcher failure

GPU completion and CPU-side resource retirement are separate events. The common
compute runtime submits graph-scope and pipeline-lease cleanup to its configured
disposal dispatcher after the backend completion stage settles. The returned
completion stage does not settle successfully until that cleanup task runs.

If the dispatcher rejects the task (for example, because the render runtime is
already shutting down), Shandy reports the dispatch failure and deliberately
does not run native-resource cleanup on the completion callback thread. The
associated leases remain retained; this is a safety-over-reclamation fallback,
not a successful cleanup path. Applications must keep the disposal dispatcher
accepting retirement work until all submitted GPU work has completed and its
cleanup tasks have drained. Shutting down the dispatcher before draining
in-flight submissions can therefore retain resources until process/device
teardown. Compute capability remains disabled until the loader integrations
provide and verify an orderly drain during shutdown.

### Drainable disposal shutdown

The common runtime provides `DrainableDisposalDispatcher` for applications
that need an explicit shutdown barrier. Prefer constructing it directly with a
`RenderThreadExecutor`; this adapter observes both task failures and
asynchronous scheduling rejection, so a rejected event-loop task cannot leave
the drain pending forever. The `Consumer<Runnable>` constructor remains
available for synchronous dispatchers whose rejection is reported by throwing.
Pass the dispatcher to the compute runtime.
Acquire-work references are created automatically for asynchronous pipeline
reloads and by `ComputePipelineRuntime.beginExecution()` when this dispatcher
is configured. A work reference remains held until GPU completion cleanup has run;
nested pipeline-cache disposal tasks are counted as well. If an admitted disposal
task throws, the dispatcher still waits for every other task and work reference,
then completes the shutdown stage exceptionally with the first failure and
subsequent failures attached as suppressed exceptions.

The compute runtime exposes `shutdownAsync()` to enforce the first
three steps in one operation:

1. Stop application code from creating new graph executions.
2. Call `ComputePipelineRuntime.shutdownAsync()`. It retires cache ownership,
   begins dispatcher shutdown, and returns a stage that completes only after
   all admitted work references and queued disposal tasks (including nested
   pipeline destruction) have drained.
3. Keep the delegate's render-thread scheduler alive while awaiting that stage.
4. Only then stop the underlying render-thread scheduler or tear down the GPU
   device.

For a non-drainable dispatcher, `shutdownAsync()` performs the normal synchronous
runtime close and returns an already-completed stage. The Fabric and NeoForge adapters currently perform their existing
shader-runtime, fullscreen-target, and GPU-backend cleanup from a mixin at the
head of `Minecraft.close()`. This is deliberately later than Fabric's
`CLIENT_STOPPING` callback (which runs from `Minecraft.stop()`, before an
integrated server is stopped) and NeoForge's `ClientStoppingEvent`: the close
hook runs on the client/render thread immediately before Minecraft begins
closing renderer-owned resources.

This lifecycle move does **not** mean the loader adapters own a
`ComputePipelineRuntime` or await its drain. No loader-created compute runtime
is currently installed. When one is introduced, its shutdown must be integrated
at this close boundary with a verified way to keep servicing render-thread
cleanup until the drain completes; simply attaching an asynchronous continuation
to `Minecraft.execute` is insufficient because the normal client loop has
already stopped.

Do not block the render thread while awaiting the stage unless the loader has
verified a shutdown-specific task-pumping mechanism that preserves render-thread
ownership and cannot deadlock on GPU completion. The delegate must really
marshal to the resource owner thread; wrapping `Runnable::run` does not provide
that guarantee. If an existing completion callback cannot enqueue cleanup, its
work reference is intentionally retained rather than performing unsafe
off-thread destruction. The current close hook only establishes the correct
late lifecycle boundary for synchronous cleanup; it does not establish a
complete asynchronous compute shutdown protocol.
