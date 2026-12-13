# Community effect example (NeoForge)

This is a runnable NeoForge consumer-mod Gradle subproject for the initial Shandy extension SPI. It is not a separately published artifact.

The example is included in the root Gradle build as `:community-effect-neoforge-example`. Build it with `./gradlew :community-effect-neoforge-example:build`. It compiles against Shandy's common API and NeoForge's Minecraft client APIs; Shandy itself must be installed at runtime.

The mod registers an `ShandyEffectProvider` on the client setup path and enables the namespaced contrast effect. Its registration and post-processing session are closed during client shutdown.

The build verifies Java integration and the produced JAR layout, including the NeoForge mod metadata, entrypoint, GLSL stages, and absence of bundled Shandy classes. Visible output, resource reload behavior, and shader compilation still need verification in a running Minecraft client.
