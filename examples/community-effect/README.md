# Community effect example

This is a runnable Fabric consumer-mod Gradle subproject for the initial Shandy extension SPI. It is not a separately published artifact.

The example is included in the root Gradle build as `:community-effect-example`. Build it with `./gradlew :community-effect-example:build`. It compiles against Shandy's common API and Fabric's client APIs; Shandy itself must be installed at runtime.

## Files

- `src/main/java/examplemod/ExampleEffects.java`: provider and registration.
- `src/main/resources/assets/examplemod/shaders/shandy/post/contrast.vsh`
- `src/main/resources/assets/examplemod/shaders/shandy/post/contrast.fsh`

## Runtime behavior

`ExampleMod` implements Fabric's `ClientModInitializer`. It registers the provider and enables the contrast effect during client initialization. The session and provider registration are closed during client shutdown. The example therefore demonstrates the full consumer lifecycle rather than only isolated source snippets.

The example exercises the namespaced shader lookup and one scalar uniform
parameter. The Gradle build verifies Java integration and the produced JAR layout, including the client entrypoint, GLSL resources, Fabric metadata, and the absence of bundled Shandy classes. Visible output, resource reload behavior, and shader compilation still need verification in a running Minecraft client. A NeoForge consumer entrypoint is not included yet.
