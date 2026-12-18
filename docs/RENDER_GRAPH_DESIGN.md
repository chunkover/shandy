# Render Graph and Execution Model

> Status: original proposal / historical design reference. The current implementation has progressed beyond this document in several areas. For implemented contracts, see [`RENDER_GRAPH.md`](RENDER_GRAPH.md), which documents the typed/versioned graph, transient resource planning, unified texture/buffer scheduling, and current native execution boundary. Neither document implies that every graph pass kind or Vulkan compute path is verified in-game.
> Last reviewed: 2026-12-18

## 1. Purpose

The render graph is the central architectural differentiator proposed for Shandy. It represents rendering work as dataflow and constraints, rather than only as an ordered list of named effects.

A graph must answer:

- What data does each pass read?
- What data does it produce?
- Which resource versions are consumed?
- Which operations must happen before others?
- Which Minecraft render stage can host the work?
- Which GPU capabilities are required?
- How long must each resource remain alive?
- Which optimizations are valid under the pass's declared semantics?

## 2. Pass model

A future pass descriptor should contain at least:

- stable pass identifier and diagnostic name;
- pass kind (built-in, custom shader, copy, resolve, composite, readback, etc.);
- typed input declarations;
- typed output declarations;
- execution-domain constraints;
- required backend capabilities;
- resource and state requirements;
- ordering constraints;
- side-effect declaration;
- optimization flags with conservative defaults.

A pass should not allocate GPU objects when it is declared or added to a graph.

## 3. Typed resources

A logical resource descriptor should express the properties that affect compatibility and execution. Candidate fields include:

- resource kind (2D texture, texture array, buffer, depth/stencil, external surface, etc.);
- pixel/storage format;
- width and height policy;
- sample count;
- mip level policy;
- color space and alpha convention;
- usage flags (sampled, color attachment, depth attachment, storage, transfer, etc.);
- ownership and lifetime class;
- external identity or import contract where applicable.

The initial Minecraft backend may support only a small subset. The model should be extensible without pretending every backend supports every format or usage.

### Resource identity and versions

A write to a logical resource should create a new graph version or otherwise make write-after-read and read-after-write dependencies explicit. Avoid ambiguous "same texture, mutate it whenever" semantics in the graph model.

External Minecraft framebuffers and textures should be imported through explicit handles whose ownership remains external unless the adapter contract says otherwise.

## 4. Graph validation

Validation should run before resource allocation and should report actionable errors.

Minimum checks:

1. Every required input is connected or explicitly imported.
2. Resource types and usage flags are compatible.
3. Dimensions and sample counts are compatible or have an explicit conversion/resolve.
4. No required dependency cycle exists.
5. Writes and reads are ordered consistently.
6. A resource is not read before it is produced unless imported/history-backed.
7. Side-effecting passes have explicit ordering constraints.
8. The selected render domain and stage are supported by the target adapter.
9. Required capabilities exist on the active backend.
10. Resource lifetimes do not escape their declared scope.

Validation errors should identify the graph, pass, input/output, and violated rule. Avoid generic "invalid pipeline" exceptions when a precise diagnostic is possible.

## 5. Scheduling

The graph compiler may topologically order independent passes while respecting explicit constraints. Determinism matters: identical graph descriptions and capabilities should produce a stable execution plan unless an explicitly documented policy says otherwise.

Scheduling must also respect Minecraft's render lifecycle. A graph can be internally valid but impossible to execute at a requested stage because its inputs are not available there. The adapter must reject or clearly report such a graph; it must not silently move work to a semantically different stage.

## 6. Resource lifetime analysis

Candidate lifetime classes:

- **Imported:** created and owned outside Shandy.
- **Transient:** needed only during one graph execution or frame.
- **Persistent:** retained across frames or executions.
- **History:** retained for temporal algorithms, with explicit invalidation conditions.
- **Exported:** intentionally handed to an external consumer; cannot be recycled until the external lifetime ends.

A later allocator may reuse transient allocations when their live intervals do not overlap and their descriptors are compatible. Reuse must account for format, dimensions, sample count, usage, aliasing restrictions, and backend rules.

Persistent and history resources require invalidation on relevant events such as resource reload, window resize, world/session changes, or backend recreation. The exact invalidation matrix must be documented and tested.

## 7. Optimization model

Optimization should be a separate compilation stage with inspectable before/after plans.

### Candidate semantics-preserving optimizations

- remove unreachable passes whose outputs are unused and which have no side effects;
- eliminate redundant copies when source/destination constraints prove the copy unnecessary;
- reuse transient allocations after lifetime analysis;
- avoid duplicate acquisition of the same immutable external input within a graph execution;
- combine compatible operations only when the framework can preserve their declared semantics.

### Approximate optimizations

- lower-resolution execution;
- reduced sample count;
- quality-tier changes;
- temporal reuse or approximations.

These must be opt-in or governed by an explicit quality policy. The chosen quality tier should be visible in diagnostics.

### Do not assume

- two passes can be fused because they are adjacent;
- two textures can alias because their dimensions match;
- a cached result remains valid after world, camera, resource, or input changes;
- an effect is pure because its name sounds mathematical;
- a custom pass has no side effects unless it declares that fact.

## 8. Execution and failure

The execution layer should distinguish graph compilation from graph execution.

Compilation produces an immutable execution plan. Execution binds the plan to a particular backend context and frame.

Runtime failures should be surfaced with pass context. The framework should define whether a failed pass aborts the graph, skips dependent work, falls back to a documented alternative, or disables the pipeline. Silent partial output is not acceptable.

Resource cleanup must be deterministic and render-thread-safe, including cleanup after partial initialization failures.

## 9. Initial implementation boundary

Do not implement a generic GPU abstraction that is much broader than Minecraft's actual supported rendering APIs. Start with the smallest real execution path needed by the targeted Minecraft version and loaders.

Recommended order:

1. backend lifecycle and render-thread contracts;
2. import and describe the real Minecraft frame input;
3. register one valid render stage on each loader;
4. execute one minimal pass;
5. implement resource creation/destruction and resize/reload invalidation;
6. add a built-in effect on top of that path;
7. only then expand graph scheduling and optimization.

## 10. Testing strategy

- Pure unit tests for graph construction, validation, dependency ordering, and lifetime analysis.
- Deterministic plan snapshots for stable scheduling.
- Adapter tests for stage availability and capability reporting.
- In-game integration tests for actual output and resource lifecycle.
- Resize/reload/world-transition tests for invalidation.
- Visual regression captures where feasible.
- Performance benchmarks with documented hardware, driver, renderer, scene, warm-up, and measurement methodology.
