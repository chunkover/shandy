# Community effect example (NeoForge)

This is a runnable NeoForge consumer-mod Gradle subproject for the initial Shandy extension SPI. It is not a separately published artifact.

The example is included in the root Gradle build as `:community-effect-neoforge-example`. Build it with `./gradlew :community-effect-neoforge-example:build`. It compiles against Shandy's common API and NeoForge's Minecraft client APIs; Shandy itself must be installed at runtime.

The mod registers an `ShandyEffectProvider` on the client setup path and installs an ordered two-pass chain on the first after-level render event:

1. `examplemod:contrast` with `amount = 0.35`.
2. Built-in `shandy:vignette` with `strength = 0.85`.

The custom contrast shader uses the ordinary contrast transform. The previous exaggerated posterization shader was a temporary diagnostic and is no longer part of the example.

The build verifies Java integration and the produced JAR layout, including the NeoForge mod metadata, entrypoint, GLSL stages, and absence of bundled Shandy classes. Actual NeoForge client output, chain execution, resource reload, and resize behavior still require runtime verification.
