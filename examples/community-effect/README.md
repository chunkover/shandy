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

The Fabric single-pass fullscreen path has been visually verified in Minecraft 26.4 on an RTX 4050 Laptop GPU. The two-pass chain configured here is the next runtime verification target; this README does not claim that chain output has already been verified. Resource reload and resize behavior also remain to be tested.

The Gradle build verifies Java integration and the produced JAR layout, including the client entrypoint, GLSL resources, Fabric metadata, and the absence of bundled Shandy classes. The equivalent NeoForge example is in `examples/community-effect-neoforge/`.
