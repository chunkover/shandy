# Community effect example

This is a minimal consumer-side example for the initial Shandy extension SPI.
It intentionally stays outside the Gradle settings: it is sample source for a
normal Fabric or NeoForge client mod, not a separately published artifact.

Replace `examplemod` with your mod's namespace and include Shandy as a
dependency for the loader you target.

## Files

- `src/main/java/examplemod/ExampleEffects.java`: provider and registration.
- `src/main/resources/assets/examplemod/shaders/shandy/post/contrast.vsh`
- `src/main/resources/assets/examplemod/shaders/shandy/post/contrast.fsh`

## Register from your client initializer

Fabric: call this from your `ClientModInitializer.onInitializeClient()`.

NeoForge: call this from your client-only mod initialization path after the
Shandy mod is available. Keep client rendering code out of dedicated-server
loading paths.

```java
ExampleEffects.register();
```

Then install the effect on Minecraft's render thread:

```java
var session = Shandy.postProcessing()
    .add(new RenderEffect("examplemod:contrast", Map.of("amount", 0.35)))
    .enable();

// When no longer needed, close on the render thread.
session.close();
```

The example exercises the namespaced shader lookup and one scalar uniform
parameter. It does not claim to replace an actual client smoke test; visible
output and reload behavior still need verification on each loader.
