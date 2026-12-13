# Fullscreen RenderPearl Pass

The Fabric and NeoForge modules now contain a matching `MinecraftFullscreenPass` adapter for Minecraft 26.4.

## Contract

- The pipeline must be compiled against the first subpass of `MinecraftFullscreenPass.layout()`.
- The fragment shader must declare a sampled texture uniform named `InSampler`.
- The vertex shader must generate a full-screen triangle from `gl_VertexID` (Minecraft's shader frontend performs its supported Vulkan builtin translation).
- The input and output views must be distinct. Sampling from the same view attached as the color output would create an unsupported read/write feedback loop.
- The output must be a compatible color attachment, and the input must be sampleable.
- The caller supplies positive output dimensions matching the attachment.
- Input, output, sampler, and compiled pipeline are borrowed for the duration of the call. This class does not close them.
- The command encoder is submitted after the pass is closed.

## Execution

The adapter creates a command encoder, opens a color-only pass against the caller's output view, binds the compiled pipeline and `InSampler`, sets the viewport, draws three vertices, closes the pass, and submits the encoder.

The helper also creates a clamp-to-edge, linear sampler. The caller owns that sampler and must release it on the graphics thread.

## Current boundary

This is a concrete draw-command path, not yet an end-to-end effect feature. The resource reload pipeline is not automatically compiled into a `PipelineCache`, and no built-in shader is currently submitted through this helper. The main world color view remains a borrowed callback-scoped input; it must be copied or sampled into a distinct Shandy-owned output before any later composition back to the screen.

An in-game smoke test is still required on both loaders. The helper's presence and a successful compile do not establish visible output or renderer compatibility.
