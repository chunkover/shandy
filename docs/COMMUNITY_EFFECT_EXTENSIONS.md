# Community Effect Extensions

> Status: initial single-pass SPI implemented; client runtime verification pending.
> Last reviewed: 2026-12-13

## Decision

Shandy should support community-authored executable effects through a small,
loader-neutral Java extension API. A mod should implement a Shandy interface,
register its effect during client initialization, and ship GLSL resources in
its own resource namespace. Shandy owns resource lookup, include expansion,
parameter validation/packing, pipeline compilation, reload, target management,
and execution.

This is deliberately more than "drop a shader file into a resource pack".
Resource-pack ingestion loads shader source snapshots and GLSL includes. The
initial public API now binds a third-party effect descriptor to a parameter
schema and shader program, and the high-level resolver uses the shared effect
registry. Fabric and NeoForge controllers propagate parameter-layout metadata
to the pipeline compiler. A runnable Fabric consumer-mod example now lives in `examples/community-effect/`; in-game verification and a NeoForge sample remain pending.

## Intended consumer experience

The implemented API uses an explicit provider registration:

```java
public final class MyEffects implements ShandyEffectProvider {
    private EffectRegistry.Registration registration;

    @Override
    public void register(EffectRegistry registry) {
        registration = registry.register(EffectDefinition.fullscreen(
            "mymod:chromatic_shift",
            new ShaderResourceId("mymod", "post/chromatic_shift"),
            new EffectParameterSchema(List.of(
                new EffectParameterSchema.Field("amount", 0.0, 1.0)
            ))
        ));
    }

    public void close() {
        if (registration != null) {
            registration.close();
            registration = null;
        }
    }
}

// Call from the consuming mod's client initializer:
Shandy.registerEffects(new MyEffects());

// Later, on Minecraft's render thread:
var session = Shandy.postProcessing()
    .add(new RenderEffect("mymod:chromatic_shift", Map.of("amount", 0.35)))
    .enable();
```

The provider should retain its registration handle and close it when its
client-side integration is removed. The handle unregisters the effect
definition; it does not own or unload the compiled shader runtime, which
remains loader-service-owned.

The code above is the current common API shape. It supports the first
fullscreen color-pass contract; it does not expose arbitrary render stages,
multi-pass effects, or direct GPU command recording.

## First extension tier (implemented contract)

The first tier supports declarative fullscreen effects with:

- one scene-color input;
- one color output;
- a vertex/fragment shader program identified by
  `ShaderResourceId(namespace, path)`;
- a scalar parameter schema with finite, inclusive range validation and
  deterministic std140-compatible packing;
- a fixed fullscreen post-processing execution path;
- no arbitrary framebuffer ownership or direct command submission.

Alpha/color-space metadata and selectable render-stage declarations are not
currently fields of `EffectDefinition`; those contracts must be added before
the API claims to support them.

The extension's shader assets live in the contributing mod's namespace:

```text
assets/<modid>/shaders/shandy/<program>.vsh
assets/<modid>/shaders/shandy/<program>.fsh
assets/<modid>/shaders/shandy/include/<file>.glsl
```

The program identifier resolves against those resources. Existing resource-pack
priority and reload behavior should continue to apply, so resource packs can
override a mod's shader intentionally. The effect ID and shader program ID are
separate identities: the effect ID is the public API contract; the program ID
is an implementation detail that may change between versions.

## Registration model

Use explicit registration from the mod's client initializer, through a
loader-neutral common registry exposed by Shandy's loader adapters. Do not
make Java `ServiceLoader` the primary discovery mechanism: Fabric and
NeoForge have different mod-loading lifecycles, and implicit classpath
discovery makes ordering, ownership, duplicate diagnostics, and side-only
loading harder to reason about.

Registration rules:

1. Effect IDs are globally unique by namespace and path. A mod should register
   effects only in its own namespace; Shandy reserves `shandy`.
2. Duplicate IDs fail with a diagnostic naming the conflicting ID. No silent
   override. Registration-owner diagnostics can be expanded in a later SPI revision.
3. Definitions are immutable after registration.
4. Registration occurs on the client initialization path, not during render.
5. Registration handles are owned by the registering mod/runtime and are
   closed during client shutdown or mod teardown where supported.
6. A malformed definition must fail before any GPU resource is allocated.
7. Shader compile failure disables only the affected effect/program generation;
   it must not corrupt other registered effects or the previous valid reload.
8. Resource reload rebuilds registered programs using one immutable source
   generation, preserving the existing lease semantics.

## Parameter ABI

The initial extension API exposes the current scalar parameter schema:
each scalar occupies a 16-byte std140-compatible slot and is read from the
corresponding `vec4.x` component. This is intentionally simple but not yet a
general-purpose typed uniform system.

For a parameterized fullscreen shader, the current RenderPearl binding
convention is:

```glsl
layout(set = 0, binding = 0) uniform sampler2D InSampler;
layout(set = 0, binding = 1, std140) uniform EffectParameters {
    vec4 effectParameter0;
    vec4 effectParameter1;
};
```

Schema fields are packed in declaration order: the first scalar is
`effectParameter0.x`, the second is `effectParameter1.x`, and so on.
Only the `.x` component of each 16-byte slot is currently populated.

Before declaring the ABI stable, Shandy must document:
- scalar ordering and byte offsets;
- alignment and total block size;
- finite-value and range validation;
- shader-side block naming and binding conventions;
- behavior for empty parameter sets;
- versioning/compatibility expectations.

Do not expose arbitrary uniform names or raw GPU buffer slices as the beginner
extension API. Later tiers may add vectors, colors, textures, and structured
inputs through explicit typed values.

## Multi-pass and advanced extensions

Do not make the first SPI pretend that every effect is a single fullscreen
pass. Blur, bloom, temporal effects, and many community effects require
multiple passes or history resources.

The initial API should reject unsupported multi-pass definitions explicitly.
A later tier should let an effect provider declare a small pass graph using
typed inputs/outputs and let Shandy allocate and schedule the resources.
Arbitrary Java callbacks that record GPU commands should be a separate
low-level escape hatch, marked side-effecting and non-optimizable unless the
provider supplies stronger contracts.

## Why this is worth doing

- Community authors can add effects without forking Shandy.
- Shandy remains responsible for loader differences and the difficult
  GLSL/resource/pipeline lifecycle integration.
- Mods can ship shader code in their own namespace without collisions.
- The high-level API can remain shader-agnostic for consumers: users choose
  an effect descriptor, not a GPU implementation.
- The ecosystem can grow without Shandy maintaining every effect itself.

## Costs and risks

- Public SPI becomes a compatibility commitment. Version it and keep the
  first contract deliberately small.
- Bad GLSL can fail compilation or produce incorrect output. Diagnostics
  must identify mod ID, effect ID, program ID, stage, and source location.
- Resource-pack overrides can change visual behavior. Document override
  semantics and include source-generation details in diagnostics.
- GPU cost is not automatically bounded. Require declared pass count,
  intermediate format, scale, and quality settings as the graph API grows.
- Shader code is not sandboxed from the GPU driver. Shandy can validate
  metadata and reject unsupported features, but cannot promise that arbitrary
  third-party GLSL is safe or performant.
- Cross-loader parity must be tested. A successful common registration does
  not prove identical render-stage timing or shader behavior on both loaders.
- Parameter ABI changes can break third-party shaders. Do not stabilize it
  until the contract has consumer examples and tests.

## Implementation sequence

1. [x] Add common `EffectRegistry`, immutable `EffectDefinition`, and
   `ShandyEffectProvider` contracts.
2. [x] Seed the shared registry with built-in effects and resolve custom IDs
   through it into shader program IDs and packed parameter blocks.
3. [x] Propagate parameter-layout metadata through the common controllers and
   both loader pipeline compilers.
4. [x] Add a runnable Fabric consumer-mod Gradle subproject with a client
   entrypoint, provider registration, namespaced GLSL stages, and a
   parameterized `Shandy.postProcessing()` call. Build it with
   `./gradlew :community-effect-example:build`. In-game verification remains
   pending; NeoForge sample integration is not included yet.
5. [ ] Verify third-party namespaced shader lookup and GLSL include behavior
   in an actual Fabric client; then add equivalent NeoForge consumer coverage.
6. [ ] Test missing shader stages, GLSL include failures, reload failure
   recovery, duplicate provider IDs, and provider teardown.
7. [ ] Stabilize and publish the SPI only after client verification.

## Non-goals for the first version

- Downloading or executing remote shader packs.
- Runtime code loading or arbitrary plugin binaries.
- A public API for arbitrary GPU command submission.
- User-provided shader text embedded in Java descriptors.
- A universal shader language abstraction beyond the GLSL backend currently
  implemented.
