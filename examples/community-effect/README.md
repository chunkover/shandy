# Community effect example

This is a runnable Fabric consumer-mod Gradle subproject for the initial Shandy extension SPI. It is not a separately published artifact.

The example is included in the root Gradle build as `:community-effect-example`. Build it with `./gradlew :community-effect-example:build`. It compiles against Shandy's common API and Fabric's client APIs; Shandy itself must be installed at runtime.

## Files

- `src/main/java/examplemod/ExampleEffects.java`: provider and registration.
- `src/main/resources/assets/examplemod/shaders/shandy/post/contrast.vsh`
- `src/main/resources/assets/examplemod/shaders/shandy/post/contrast.fsh`

## Runtime behavior

The example registers a namespaced, parameterized community effect and installs an ordered two-pass chain on the first level render callback:

1. `examplemod:contrast` with `amount = 0.35`.
2. Built-in `shandy:vignette` with `strength = 0.85`.

The custom contrast shader uses the ordinary contrast transform; the temporary high-contrast posterization shader was used only for the initial visual smoke test and has been removed.

The Fabric single-pass fullscreen path has been visually verified in Minecraft 26.4 on an RTX 4050 Laptop GPU. The Fabric two-pass chain was subsequently reported working in an actual Minecraft 26.4 client on 2026-12-14 (the user did not retain a screenshot). This is recorded as a user-reported runtime check, distinct from the independently captured single-pass visual verification. Resource reload and resize behavior remain to be tested.

The returned PostProcessing.Session supports updateParameters(List<RenderEffect>) for ordered multi-pass chains. Updates preserve effect count, IDs, and order and publish atomically for a subsequent frame without recompiling shader pipelines. This capability is currently implemented for chain sessions, not single-effect sessions.

The Gradle build verifies Java integration and the produced JAR layout, including the client entrypoint, GLSL resources, Fabric metadata, and the absence of bundled Shandy classes. The equivalent NeoForge example is in `examples/community-effect-neoforge/`.
