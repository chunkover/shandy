# Community Effect Extensions

> Status: initial single-pass SPI and Fabric/NeoForge consumer build examples implemented; client runtime verification pending.
> Last reviewed: 2026-12-13

## Decision

Shandy supports community-authored executable effects through a small,
loader-neutral Java extension API. A mod implements a Shandy interface,
registers its effect during client initialization, and ships GLSL resources in
its own resource namespace. Shandy owns resource lookup, include expansion,
parameter validation/packing, pipeline compilation, reload, target management,
and execution.

The initial public API binds a third-party effect descriptor to a parameter
schema and shader program. The high-level resolver uses the shared effect
registry, and both loader controllers propagate parameter-layout metadata to
their pipeline compilers. Runnable consumer-mod Gradle examples exist for
Fabric (`examples/community-effect/`) and NeoForge
(`examples/community-effect-neoforge/`). Both build and JAR-layout
verification are part of the root Gradle build.

## Intended consumer experience

The implemented API uses explicit provider registration:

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

The provider retains its registration handle and closes it when its
client-side integration is removed. The handle unregisters the effect
definition; it does not own or unload the compiled shader runtime, which
remains loader-service-owned.

The first contract supports one fullscreen color pass. It does not expose
arbitrary render stages, multi-pass effects, or direct GPU command recording.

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
currently fields of `EffectDefinition`.

Shader assets live in the contributing mod's namespace:

```text
assets/<modid>/shaders/shandy/<program>.vsh
assets/<modid>/shaders/shandy/<program>.fsh
assets/<modid>/shaders/shandy/include/<file>.glsl
```

Resource-pack priority and reload behavior apply, so resource packs can
override a mod's shader. The effect ID and shader program ID are separate:
the effect ID is the public API contract; the program ID is an implementation
detail.

## Registration model

Use explicit registration from the mod's client initializer, through the
loader-neutral common registry exposed by Shandy's loader adapters. Do not
make Java `ServiceLoader` the primary discovery mechanism: Fabric and
NeoForge have different mod-loading lifecycles, and implicit classpath
discovery makes ordering, ownership, duplicate diagnostics, and side-only
loading harder to reason about.

Registration rules:

1. Effect IDs are globally unique by namespace and path. A mod should register
   effects only in its own namespace; Shandy reserves `shandy`.
2. Duplicate IDs fail with a diagnostic naming the conflicting ID.
3. Definitions are immutable after registration.
4. Registration occurs on the client initialization path, not during render.
5. Registration handles are owned by the registering mod/runtime and are
   closed during client shutdown or mod teardown where supported.
6. A malformed definition must fail before any GPU resource is allocated.
7. Shader compile failure disables only the affected effect/program generation.
8. Resource reload rebuilds registered programs using one immutable source
   generation, preserving existing lease semantics.

## Parameter ABI

Each scalar occupies a 16-byte std140-compatible slot and is read from the
corresponding `vec4.x` component. This is intentionally simple, not a
general-purpose typed uniform system.

For a parameterized fullscreen shader, the current binding convention is:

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

Before declaring the ABI stable, document scalar ordering and byte offsets,
alignment and total block size, validation, shader-side naming/bindings,
empty parameter behavior, and version compatibility.

## Multi-pass and advanced extensions

Blur, bloom, temporal effects, and many community effects require multiple
passes or history resources. The initial API rejects unsupported multi-pass
definitions. A later tier should let providers declare a small pass graph
using typed inputs/outputs and let Shandy allocate and schedule resources.
Arbitrary Java callbacks that record GPU commands should remain a separate
low-level escape hatch.

## Why this is worth doing

- Community authors can add effects without forking Shandy.
- Shandy handles loader differences and GLSL/resource/pipeline lifecycle.
- Mods ship shader code in their own namespace without collisions.
- Consumers choose effect descriptors rather than GPU implementations.
- The ecosystem can grow without Shandy maintaining every effect itself.

## Costs and risks

- Public SPI becomes a compatibility commitment; keep the first contract small.
- Bad GLSL can fail compilation or produce incorrect output. Diagnostics
  should identify mod ID, effect ID, program ID, stage, and source location.
- Resource-pack overrides can change visual behavior.
- GPU cost is not automatically bounded; future graph APIs need pass/resource
  budgets and quality controls.
- Shader code is not sandboxed from the GPU driver.
- Cross-loader parity requires actual client testing.
- Parameter ABI changes can break third-party shaders; do not stabilize it
  until verified by consumer examples and tests.

## Implementation sequence

1. [x] Add common `EffectRegistry`, immutable `EffectDefinition`, and
   `ShandyEffectProvider` contracts.
2. [x] Seed the shared registry with built-in effects and resolve custom IDs
   into shader program IDs and packed parameter blocks.
3. [x] Propagate parameter-layout metadata through common controllers and both
   loader pipeline compilers.
4. [x] Add a runnable Fabric consumer-mod Gradle subproject and verify its JAR.
5. [x] Add an equivalent NeoForge consumer-mod Gradle subproject and verify its
   JAR.
6. [ ] Verify namespaced shader lookup, GLSL include behavior, compilation,
   visible output, and reload in actual Fabric and NeoForge clients.
7. [ ] Test missing stages, include failures, reload recovery, duplicate IDs,
   and provider teardown.
8. [ ] Stabilize and publish the SPI only after client verification.

## Non-goals for the first version

- Downloading or executing remote shader packs.
- Runtime code loading or arbitrary plugin binaries.
- A public API for arbitrary GPU command submission.
- User-provided shader text embedded in Java descriptors.
- A universal shader language abstraction beyond the GLSL backend currently
  implemented.
