# Progress Log

## Milestone 1 — Placement core
- **Date**: 2026-12-11
- **What was done**:
  - Added pure-Java (zero Minecraft imports) placement engine in `dev.you.aibuilder.place`: `BlockCoord`, `BatchId`, `Placement`, `WorldBlockAccess`, `UndoStack` (50-batch cap, reverse-order replay), `PlacementQueue` (40 blocks/tick default, fast-build toggle, no-op skip, unloaded-chunk pause/resume, batch cancellation), and `DebugHouse` (hardcoded 7x7 cottage sorted bottom-up).
  - Added thin Minecraft/Fabric adapters in `dev.you.aibuilder.mc`: `ServerWorldBlockAccess` (using `BlockStateParser` with state cache and `UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE | UPDATE_SUPPRESS_DROPS` flags) and `PlacementManager` (per-dimension queues, shared `UndoStack`, `ServerTickEvents.END_WORLD_TICK`, `ServerLifecycleEvents.SERVER_STOPPED`).
  - Wired `/ai test` and `/ai undo` in `AiBuilderMod` via `CommandRegistrationCallback`.
  - Added JUnit 5 tests (`UndoStackTest`, `PlacementQueueTest`, `DebugHouseTest`).
- **Deviations from spec**:
  - `PlacementQueue` and `UndoStack` use pure-Java `BlockCoord` and `String` block state specs behind `WorldBlockAccess` (rather than `BlockPos` / `BlockState` directly) so all placement, throttling, chunk-pause, and undo logic runs under JUnit 5 without Minecraft, per Section 2.
  - Unloaded chunks pause the queue at `peekFirst()` instead of polling/requeuing to the tail so bottom-up support order is strictly preserved.
- **Verification**:
  - `./gradlew test` passed (all unit tests in `SanityTest`, `UndoStackTest`, `PlacementQueueTest`, `DebugHouseTest`).
  - `./gradlew runServer` live test: `ai test` queued 391 blocks (`batch-1`) and completed across ticks; `ai undo` restored all 355 modified blocks cleanly and shut down with exit code 0.
- **What is next**:
  - **Milestone 2 (Ghost preview)**: Inspect client world rendering (`WorldRenderEvents`) and Fabric networking (`CustomPayload` / `PayloadTypeRegistry` / `ServerPlayNetworking` / `ClientPlayNetworking`); implement `GhostSet`, `GhostRenderer` interface + implementation in `render/`, and preview/confirm/cancel packet flow.
- **Known issues**:
  - None.

## Milestone 0 — Setup
- **Date**: 2026-12-11
- **What was done**:
  - Scaffolded Fabric `1.21.1` project (`mod id: aibuilder`, `package: dev.you.aibuilder`, split client/common source sets) with Mojang official mappings (`loom.officialMojangMappings()`), Fabric Loader `0.20.1`, Fabric API `0.116.19+1.21.1`, Fabric Loom `1.15.5`, Gradle `9.8.2`, and JUnit `5.11.4`.
  - Created minimal `AiBuilderMod` (`src/main/java`), `AiBuilderClient` (`src/client/java`), `fabric.mod.json`, and `SanityTest` (`src/test/java`).
  - Ran `./gradlew genSources` (decompiled 4,064 common + 1,299 client Minecraft classes) and `./gradlew test` (passed).
  - Installed Ollama `0.40.21` via Homebrew, started service on `http://localhost:11434`, pulled `qwen2.5:7b`, and verified via `/api/tags`.
  - Launched `./gradlew runClient` and verified in `run/logs/latest.log` that `aibuilder` loaded both common and client entrypoints on Minecraft `1.21.1`.
  - Recorded pinned versions in `docs/VERSION.md`.
- **Deviations from spec**:
  - Used `loom_version=1.15.5` instead of `1.19-SNAPSHOT` because `1.19-SNAPSHOT` requires JVM 25+ while the host runs JDK `24.0.2`.
  - Run `genSources` and `test` as separate Gradle invocations to avoid Gradle 9 implicit-dependency validation errors between Vineflower source generation and `compileJava`.
  - Cubiomes CLI (`tools/cubiomes-cli`) is deferred to Milestone 6/7 as in the milestone table (Section 16).
- **What is next**:
  - **Milestone 1 (Placement core)**: Inspect decompiled `ServerLevel`, `BlockPos`, `BlockState`, `CommandSourceStack`, and Fabric command/tick APIs; build `Placement`, `BatchId`, `UndoStack`, `PlacementQueue`, and `/ai test` hardcoded house + `/ai undo` with JUnit tests for `UndoStack` and `PlacementQueue` logic.
- **Known issues**:
  - None.
