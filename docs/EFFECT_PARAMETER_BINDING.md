# Effect parameter binding

## Status

This document records the parameter ABI and the current Minecraft 26.4
RenderPearl implementation. The CPU-to-GPU path is now wired for Vignette in
both loader adapters; actual in-game visual verification is still pending.

Grayscale, invert, and sepia remain parameterless. Saturation, vignette, and
blur use scalar parameter blocks. Bloom remains an unsupported descriptor.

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
4. Upload the block through the current command encoder's transient memory,
   using the device's `minUniformOffsetAlignment`, and bind the returned
   `GpuBufferSlice` by the matching shader uniform-block name. This keeps the
   allocation scoped to the submitted command stream instead of introducing a
   separately managed persistent buffer.
5. Keep the uniform declaration and pipeline `BindGroupLayout` in sync. The
   first parameterized program declares the sampler at binding 0 and its UBO
   at binding 1.

## Common-side implementation status

The common module now contains `EffectParameterSchema` and `EffectParameterBlock`.
Schemas validate exact parameter names and inclusive ranges, reject non-finite float conversions, and pack scalars into deterministic 16-byte slots. The returned block exposes fresh read-only `ByteBuffer` views. Unit tests cover packing, invalid input, duplicate fields, and view immutability.

The common module now carries the immutable packed block inside each resolved
effect. Both loader adapters upload non-empty blocks with
`CommandEncoder.transientMemory().uploadGpu(..., minUniformOffsetAlignment,
GpuBuffer.USAGE_UNIFORM)` and bind the returned slice as
`EffectParameters`. The encoder is submitted before the frame callback returns;
no standalone GPU buffer is retained by Shandy.

## First parameterized effect

Vignette and saturation use the single-pass parameter path. Saturation uses
`saturation` in [0, 2]: 0 is grayscale, 1 preserves input saturation, and 2
doubles the distance from Rec. 709 luminance.

Gaussian blur uses `radius` in (0, 16] pixels. The chain planner expands one
public blur descriptor into two internal passes using the same shader program:
axis 0 performs horizontal convolution and axis 1 performs vertical
convolution. Each internal pass receives a 32-byte std140 block: `radius` in
the first vec4 x component and `axis` in the second vec4 x component. The
separable 9-tap Gaussian-weighted kernel samples symmetrically around the
center pixel. The two passes alternate the existing ping-pong targets, so no
new target allocation or special loader adapter is needed.

The bundled vignette shader preserves input alpha and defines a centered
normalized-UV radial falloff. Its GLSL block contains one `vec4` slot, with
`strength` stored in the x component. The public API remains
`Effects.vignette(double strength)`; shader and buffer details stay inside
the platform adapters.

## Deferred work

- Bloom requires extraction, downsampling, blur, and composition stages.
- Push constants remain an option only after the pipeline builder and shader
  frontend path are verified end-to-end for the target Minecraft version.
- Vignette, saturation, and Gaussian blur are registered as supported after both loader adapters compile; their visual output and shader reflection still require client smoke tests.

## Verification references

The implementation uses the Minecraft 26.4 RenderPearl API surface:
`RenderPass.setUniform(String, GpuBufferSlice)`,
`CommandEncoder.transientMemory()`,
`TransientMemory.uploadGpu(ByteBuffer, long, int)`, and
`DeviceLimits.minUniformOffsetAlignment()`. Both Fabric and NeoForge compile
against their pinned 26.4 dependencies. A running client is still required to
verify shader compilation, reflected bindings, and the visible vignette output.
