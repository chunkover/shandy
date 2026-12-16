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
and sample count (zero means unconstrained). Compilation checks these
constraints against the referenced resource descriptor, in addition to
sampled/attachment usage and ownership rules.

A pass that produces version N greater than one must also consume version N-1
of the same logical resource. This makes updates explicit and gives the
compiler an unambiguous dependency edge. A pass may read version N and write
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
intervals, resource-version-to-allocation assignments, and allocation groups.
It contains no native GPU handles and does not allocate or destroy resources.

The versioned graph rejects a pass that reads and writes the exact same
resource version. Updating a resource must use distinct SSA versions, with
version N consuming N-1 when N is greater than one.

This planner is not yet connected to Fabric or NeoForge GPU allocation. It
does not implement texture creation, alias barriers, attachment transitions,
subresource tracking, or runtime resize/reload invalidation. Those remain
backend integration work rather than behavior implied by this CPU plan.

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

This is native resource materialization, not graph execution. No pass
attachments are bound from graph slots yet; imported Minecraft targets,
depth attachment execution, barriers/transitions, history resources,
resize/reload invalidation, and frame/in-flight execution ownership remain
future work. Fabric and NeoForge compile/runtime verification must be tracked
separately; a successful build does not establish GPU behavior.

## Compiled pass dispatch and scoped slot bindings

`RenderGraphExecutor.execute(compiledGraph, allocations, externalResolver, passExecutor)` now walks the compiler's deterministic pass order and resolves each declared input and output slot immediately before invoking the pass callback. Transient versions are acquired from the graph's `AllocationSet`; imported, persistent, history, and exported versions are resolved by the caller. Every binding carries its resource version and descriptor alongside its borrowed value.

All leases for a pass remain open throughout its callback and are closed in reverse acquisition order before the next pass begins. A callback must not retain a bound value after it returns. If slot resolution or pass execution fails, the current pass's acquired leases are still closed and the exception propagates; later passes are not run.

This establishes the loader-neutral scheduling and resource-binding boundary. The callback is still responsible for backend-specific command recording. It does not yet create RenderPearl render passes from arbitrary graph slots, import Minecraft's main color/depth targets, define attachment load/store operations, insert barriers/transitions, or coordinate submission completion with GPU in-flight work. The existing Fabric and NeoForge fullscreen effect paths remain separate until those backend operations are implemented and runtime-tested.

Pass callback failures remain the primary exception if lease cleanup also fails. Cleanup exceptions are attached as suppressed exceptions, while cleanup failures without a primary pass failure are reported as an aggregate cleanup exception. This prevents resource teardown from hiding the actual rendering failure.
