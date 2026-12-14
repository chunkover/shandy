# Fullscreen RenderPearl Pass

The Fabric and NeoForge modules now contain a matching `MinecraftFullscreenPass` adapter for Minecraft 26.4.

## Contract

- The pipeline must be compiled against the first subpass of `MinecraftFullscreenPass.layout()`.
- The fragment shader must declare a sampled texture uniform named `InSampler`.
- The vertex shader must generate a full-screen triangle from `gl_VertexIndex` (Minecraft's shader frontend performs its supported Vulkan builtin translation).
- The input and output views must be distinct. Sampling from the same view attached as the color output would create an unsupported read/write feedback loop.
- The output must be a compatible color attachment, and the input must be sampleable.
- The caller supplies positive output dimensions matching the attachment.
- Input, output, sampler, and compiled pipeline are borrowed for the duration of the call. This class does not close them.
- The command encoder is submitted after the pass is closed.

## Execution

The adapter creates a command encoder, opens a color-only pass against the caller's output view, binds the compiled pipeline and `InSampler`, sets the viewport, draws three vertices, closes the pass, and submits the encoder.

The helper also creates a clamp-to-edge, linear sampler. The caller owns that sampler and must release it on the graphics thread.

## Current boundary

The loader adapters now expose `registerFullscreenTargetListener(...)`, which supplies a common `FullscreenTargetSnapshot<GpuTextureView>`: a borrowed main-scene color input plus a distinct Shandy-owned RGBA8 output attachment. The output is allocated lazily, resized to the observed main-view dimensions, and released at client shutdown. Both views are callback-scoped; GPU work using them must be recorded and submitted before the callback returns.

This is still not a turnkey effect feature. Consumers must register and compile both an effect program against `FULLSCREEN_COLOR` and a copy/composite program against `COLOR_ONLY`, then invoke the effect and composite methods in sequence from the same callback. Shandy does not yet ship a built-in effect or copy shader. The main view's sample/copy compatibility must be validated for the active renderer and target usage before reading it. The Fabric post-pass callback also precedes some later overlay/OIT work, while NeoForge's AfterLevel hook runs after level rendering; these hooks do not promise identical final-frame contents. The composite pass writes into the main color attachment at the callback's stage, so later renderer stages may still draw over it.

An in-game smoke test is still required on both loaders. The helper's presence and a successful compile do not establish visible output or renderer compatibility.
