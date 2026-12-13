# Effect parameter binding

## Status

This document records the verified Minecraft 26.4 RenderPearl constraints for
parameterized built-in effects. It is an implementation design note, not a
claim that effect parameters are currently uploaded to the GPU.

At present, `RenderEffect` carries immutable finite `double` parameters,
but the bundled grayscale, invert, and sepia programs accept no parameters.
The catalog intentionally rejects non-empty parameter maps for those effects.
Blur, bloom, and vignette remain unsupported descriptors.

## Verified RenderPearl interface

The 26.3/26.4 RenderPearl frontend exposes these relevant operations on
`com.mojang.renderpearl.api.commands.RenderPass`:

- `setUniform(String, GpuTextureView, GpuSampler)` for sampled textures;
- `setUniform(String, GpuBuffer)` and `setUniform(String, GpuBufferSlice)`
  for buffer-backed uniforms;
- `pushConstants(ByteBuffer)` for pipeline push constants.

There is no scalar `setUniform(name, float)` or vector overload. A parameter
cannot be passed directly as a Java primitive through the current public
RenderPass API. `GpuDevice` can create a buffer from a `ByteBuffer`, and
`GpuBuffer.Usage.USAGE_UNIFORM` identifies uniform-buffer usage.

This means a parameterized effect needs an explicit buffer-backed ABI (or a
separately validated push-constant ABI), not an assumed scalar-uniform call.

## Chosen direction

The first implementation should use a small, deterministic uniform-buffer
layout for Shandy-owned built-in effects:

1. Define parameter schemas alongside each built-in effect binding. Each schema
   specifies accepted parameter names, ranges, defaults, and packed field
   layout. Unknown and missing required parameters must fail during CPU-side
   plan resolution, before GPU allocation.
2. Convert validated public `double` values to finite 32-bit floats only at
   the backend boundary. Reject values that overflow to non-finite floats.
3. Pack values into a documented byte layout with explicit offsets, alignment,
   and byte order. Do not rely on Java map iteration order or GLSL compiler
   reflection order.
4. Create a buffer with uniform usage, bind its slice by the matching shader
   uniform-block name, and keep it alive until the submitted render work no
   longer references it. Buffer lifetime must follow the same render-thread
   and frame ownership rules as samplers and pipeline leases.
5. Add CPU packing tests and backend contract tests before enabling any
   parameterized built-in effect.

## Common-side implementation status

The common module now contains `EffectParameterSchema` and `EffectParameterBlock`.
Schemas validate exact parameter names and inclusive ranges, reject non-finite float conversions, and pack scalars into deterministic 16-byte slots. The returned block exposes fresh read-only `ByteBuffer` views. Unit tests cover packing, invalid input, duplicate fields, and view immutability.

This is the CPU-side ABI foundation only. It is not yet bound to a RenderPearl GPU buffer, and no effect is enabled by this work alone. The shader block declaration, GPU buffer creation/binding, and frame-safe buffer lifetime still require verification against the pinned 26.4 runtime.

## First parameterized effect

Vignette is the preferred first implementation because it is a single pass
with one bounded scalar parameter (`strength` in [0, 1]). It exercises the
complete parameter path without requiring the multi-pass graph expansion that
Gaussian blur and bloom need.

The vignette shader should preserve input alpha and define its coordinate
space and falloff explicitly. The public API should remain
`Effects.vignette(double strength)`; shader and buffer details stay inside
the platform adapters.

## Deferred work

- Gaussian blur requires one public effect to expand into horizontal and
  vertical internal passes, with explicit intermediate-target planning.
- Bloom requires extraction, downsampling, blur, and composition stages.
- Push constants remain an option only after the pipeline builder and shader
  frontend path are verified end-to-end for the target Minecraft version.
- No parameterized effect should be marked supported until both loader
  adapters compile and the effect has been smoke-tested in a client.

## Verification references

The design was checked against the RenderPearl API surface used by Minecraft
26.3/26.4: `RenderPass`, `GpuDevice`, and `GpuBuffer`. The project must still
verify exact shader uniform-block syntax and runtime binding behavior against
its pinned Minecraft 26.4 development dependencies before shipping the first
parameterized effect.
