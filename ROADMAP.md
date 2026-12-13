# Roadmap

## Phase 0 — Project foundation
- [x] Establish repository and project identity.
- [x] Define loader-independent effect descriptors.
- [x] Define immutable ordered pipeline model and builder.
- [x] Add validation tests for the public API.
- [x] Configure Architectury Loom multi-loader build.
- [x] Add Fabric and NeoForge modules.
- [x] Pin Minecraft 26.4, Java 25, and initial loader versions.
- [ ] Add Gradle wrapper and CI.

## Phase 1 — First executable rendering path
- [ ] Implement backend lifecycle and render-thread contract.
- [ ] Register a client render stage on Fabric.
- [ ] Register the equivalent client render stage on NeoForge.
- [ ] Execute one built-in full-screen effect in-game.
- [ ] Verify resize and resource-reload behavior.

## Phase 2 — Developer experience
- [ ] Add a consumer example mod.
- [ ] Add high-level Java API for attaching effects to supported render stages.
- [ ] Add custom shader registration and uniform binding.
- [ ] Publish API documentation and compatibility matrix.

## Phase 3 — Pipeline engine
- [ ] Add explicit render-pass inputs and outputs.
- [ ] Add dependency validation and cycle detection.
- [ ] Add transient render-target lifetime analysis.
- [ ] Add safe pass fusion where semantics are preserved.
- [ ] Add per-pass profiling.

## Phase 4 — Compatibility and ecosystem
- [ ] Test Fabric and NeoForge independently.
- [ ] Test coexistence with Sodium and Iris.
- [ ] Document supported combinations and known limitations.
- [ ] Stabilize public API before the first non-snapshot release.
