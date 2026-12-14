# Client Runtime Smoke Testing

> Status: staging execution is automated; actual Minecraft client launch and rendering remain unverified.
> Last reviewed: 2026-12-14

## Purpose

The normal Gradle build proves that Shandy and its consumer examples compile against the pinned Minecraft/loader APIs. It does not initialize a Minecraft client, create a GPU device, execute a render pass, or prove visible output.

The next verification layer must run an actual client with Shandy and the matching community consumer example loaded.

## Supported development launch tasks

The current build uses Fabric Loom for the Fabric module and ModDevGradle for NeoForge.

- Fabric: `:fabric:runClient`
- NeoForge: `:neoforge:runClient`

Both task configurations are verified in CI with Gradle `--dry-run`. CI also executes both staging tasks and inspects the resulting JARs in their intended development `mods` directories, including loader metadata, the consumer entrypoint, and shader assets. Each run task depends on its corresponding staging task.

The staging check proves that the example JAR is actually copied to the configured directory. The dry-run verifies task registration and dependency wiring. Neither check starts Minecraft, initializes a graphics device, or proves a Shandy effect rendered. A client process remaining open is not a passing test, and a successful launch alone does not prove visible output.

## Verification layers

### Layer 1 — compile and package (automated today)

The root `gradle build` verifies all modules and both consumer example JAR layouts. This is the existing GitHub Actions gate.

### Layer 2 — client initialization and first rendered frame

Run the actual Fabric and NeoForge clients with the corresponding community example mod. The example registers a namespaced parameterized effect during loader client setup, then enables its GPU-backed post-processing session from the first level-render callback. This deliberately avoids creating or registering GPU resources from a mod initialization callback, which may run before Minecraft has created its rendering device.

A future smoke-test harness should emit machine-readable milestones for:

1. Minecraft client reached the title screen.
2. Shandy entrypoint initialized.
3. Example consumer mod registered its provider and installed its session.
4. Shader source generation containing the example vertex and fragment stages was published.
5. The example effect pipeline compiled and was published.
6. The composite pipeline compiled and was published.
7. At least one world-render callback was received.
8. Both fullscreen effect and composite passes were submitted successfully.

The harness should exit the client only after the required milestones have been observed, or fail with a bounded timeout and retain the complete client log. It must not treat a timeout or forced process termination as success.

The runnable consumer examples defer `PostProcessing.Builder.enable()` until a level-render callback (`LevelRenderEvents.AFTER_RENDER_PASS` on Fabric and `RenderLevelStageEvent.AfterLevel` on NeoForge). This is the first point in the example lifecycle where the render loop is actively processing a level; it avoids assuming that client initialization or `FMLClientSetupEvent.enqueueWork` implies a ready graphics context. The public synchronous `enable()` API still requires its caller to be on the graphics thread.

The loader adapters emit one-time, grep-friendly markers when the corresponding events occur:

- `SHANDY_SMOKE: world-render-callback` — a valid, sampleable main scene color target reached the loader render callback.
- `SHANDY_SMOKE: fullscreen-effect-submitted` — the effect pass execution/submission method returned successfully.
- `SHANDY_SMOKE: fullscreen-composite-submitted` — the composite pass execution/submission method returned successfully.

These markers are emitted once per client process. The submission markers confirm that Shandy reached the respective backend submission calls without a synchronous exception; they do not prove GPU completion or pixel correctness. Pipeline publication remains independently visible in the shader runtime logs.

The current controller skips a frame when either pipeline is not yet available. Therefore, merely observing that the example mod called `enable()` is insufficient; the harness must observe successful pass submission.

### Layer 3 — reload and resize

Once Layer 2 is stable, automate:
- reload after initial successful compilation;
- recovery after a temporarily missing or invalid shader stage;
- recovery after an include becomes available;
- preservation of the previous published pipeline after a failed reload;
- fullscreen target resize after the window dimensions change;
- clean client shutdown with no leaked Shandy-owned GPU resources.

Use deterministic test resources and explicit completion markers. Avoid relying on arbitrary sleeps as proof that a reload or resize finished.

### Layer 4 — visual correctness

A successful draw submission is not proof that the resulting pixels are correct. Visual verification needs a controlled scene and a reliable capture/comparison method. This is a separate gate from compile, initialization, and GPU submission.

## Headless CI considerations

GitHub-hosted Linux runners do not provide a normal desktop session by default. A client smoke job therefore needs a virtual display and a graphics backend compatible with the Minecraft version being tested. Before adding a required CI job:

- verify the pinned Loom and ModDevGradle versions can launch the exact Minecraft 26.4 client in the runner image;
- verify the required native graphics stack is available;
- prove that the test client can start and render at least one frame;
- use bounded startup and completion timeouts;
- upload logs and crash reports on failure;
- keep Fabric and NeoForge results separate so one loader cannot mask the other's failure.

The repository's exact client task names are confirmed by CI dry-runs, but the headless graphics path is still unverified. Do not infer that task registration guarantees a successful client launch under Xvfb or Mesa. NeoForge ModDevGradle also supports GameTest server runs, but a GameTest server does not exercise client GPU rendering.

## Current acceptance status

- [x] Both loader variants compile in CI.
- [x] Fabric and NeoForge consumer example JARs are checked for required metadata, entrypoints, and shader assets.
- [x] Resolve the Fabric and NeoForge client launch task graphs in CI.
- [x] Wire each client launch task to stage its matching community example JAR.
- [x] Execute both staging tasks in CI and inspect the staged JAR contents.
- [ ] Launch a Fabric 26.4 client with the community example.
- [ ] Launch a NeoForge 26.4 client with the community example.
- [ ] Observe successful effect and composite pipeline publication in both clients.
- [ ] Observe successful fullscreen effect and composite submission in both clients.
- [ ] Automate resource reload and resize scenarios.
- [ ] Establish a deterministic visual output check.

Do not mark client runtime or visible rendering as verified until the corresponding acceptance item has reproducible evidence.
