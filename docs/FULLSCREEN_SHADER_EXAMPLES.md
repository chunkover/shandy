# Built-in fullscreen shader examples

Shandy bundles a small pair of fullscreen-triangle examples in both loader
artifacts. They are ordinary Shandy shader resources and therefore follow the
same resource-pack override and reload rules as consumer shaders.

## Resources

- `shandy:examples/post/fullscreen`: shared fullscreen-triangle vertex stage.
- `shandy:examples/post/copy`: identity copy fragment stage.
- `shandy:examples/post/grayscale`: Rec. 709 luminance grayscale fragment stage.

The stages are loaded from:

`assets/shandy/shaders/shandy/examples/post/<name>.vsh|fsh`

## Registering the programs

Register these on the Minecraft render thread after the shader runtime service
has been installed:

```java
ShaderResourceId vertex = new ShaderResourceId("shandy", "examples/post/fullscreen");
ShaderResourceId copy = new ShaderResourceId("shandy", "examples/post/copy");
ShaderResourceId grayscale = new ShaderResourceId("shandy", "examples/post/grayscale");

FabricShaderRuntimeService.registerProgram(
    grayscale, RenderPassProfile.FULLSCREEN_COLOR);
FabricShaderRuntimeService.registerProgram(
    copy, RenderPassProfile.COLOR_ONLY);
```

Use the same calls with `NeoForgeShaderRuntimeService` on NeoForge.

The grayscale fragment program is the effect pass; the copy fragment program
is the composite pass. Both share the same vertex stage by using the same
resource path for the vertex program. The pipeline compiler resolves vertex
and fragment stages by one program ID, so in practice register complete
program IDs. The bundled resource layout therefore also provides matching
vertex stages for each fragment program:

- `shandy:examples/post/grayscale`
- `shandy:examples/post/copy`

Inside a fullscreen-target listener, acquire both leases, run the grayscale
pass, then composite the intermediate result with the copy pass:

```java
try (GpuSampler sampler = FabricRenderTargetEvents.createFullscreenSampler()) {
    var effect = FabricShaderRuntimeService.tryAcquirePipeline(grayscale);
    var composite = FabricShaderRuntimeService.tryAcquirePipeline(copy);
    if (effect.isPresent() && composite.isPresent()) {
        try (var effectLease = effect.orElseThrow();
             var compositeLease = composite.orElseThrow()) {
            FabricRenderTargetEvents.renderFullscreenEffect(snapshot, effectLease, sampler);
            FabricRenderTargetEvents.compositeFullscreenEffect(snapshot, compositeLease, sampler);
        }
    } else {
        effect.ifPresent(PipelineCache.Lease::close);
        composite.ifPresent(PipelineCache.Lease::close);
    }
}
```

The example intentionally leaves listener registration and imports to the
consumer. It demonstrates the API sequence; it does not claim that every
renderer exposes a compatible scene target or that the result has been
verified in-game. The exact Minecraft 26.4 shader frontend and GPU backend
must still be smoke-tested on Fabric and NeoForge.

Both shader stages use the same fullscreen-triangle vertex source. Each
program ID must have its own matching `.vsh` and `.fsh` pair; the resources
are duplicated by design so the registry remains a simple program-ID-to-stage
mapping.
