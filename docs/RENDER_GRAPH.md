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
