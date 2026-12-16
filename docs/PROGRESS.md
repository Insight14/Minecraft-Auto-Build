# Progress Log

## Creative, Varied & Occasionally Basic Interiors (Archives 2 & 3)
- **Date**: 2026-12-16
- **What was done**:
  - Analyzed 14 interior design references across `Archive 2.zip` (general, rustic dining/hearth, starter bedrooms, kitchens, and modern lounges/bedrooms) and `Archive 3.zip` (treehouse & nature-filled interiors).
  - Expanded `palettes.json` (`162` verified MC `1.21.1` block IDs in `Palettes.allKnownBlocks()`) with interior and botanical blocks (`smoker`, `cauldron`, `lectern`, `flower_pot`, `potted_azalea_bush`, `potted_flowering_azalea_bush`, `potted_cherry_sapling`, `potted_fern`, `moss_carpet`, biome carpets, biome wool/beds, `spore_blossom`, `cave_vines`, `end_rod`, `sea_lantern`, `ochre_froglight`, `white_candle`, `sea_pickle`, `decorated_pot`, `jukebox`, `enchanting_table`, `cartography_table`, `amethyst_cluster`, `iron_trapdoor`, `smooth_quartz_slab`, `quartz_stairs`, `heavy_weighted_pressure_plate`).
  - Upgraded `Interior` (`PlanCompiler` now passes `designSeed` while preserving deterministic `designSeed == 0L` behavior) with SplitMix64 seed mixing and modular room assemblies across 4 themes:
    - `BASIC_STARTER` (~25% of seeds across archetypes): intentionally uncluttered, breathable layouts with essential bed/workstations, simple credenza, and light carpet.
    - `MODERN_SLEEK`: platform/headboard beds with concrete nightstands, L-shaped quartz/stair lounge sofas, coffee tables with candles/plants, kitchenettes (`barrel` + `smoker` + `cauldron` + `iron_trapdoor` vent), study desks, bordered area rugs, and `sea_lantern` pendants.
    - `COZY_HEARTH`: corner hearths/kitchens, candlelit dining tables with stair chairs, `bookshelf` + `lectern`/`jukebox` corners, and upstairs bedrooms in multi-story builds.
    - `BOTANICAL_CONSERVATORY`: indoor `moss_block` + `flowering_azalea`/leaf planters, woodland rugs, and high-headroom hanging leaves / `cave_vines` / `spore_blossom` accents.
  - Upgraded `TreehouseGenerator` main pod interiors with SplitMix64-selected themes (`BASIC_TREETOP` ~25%, `COZY_NATURE_NEST`, `CANOPY_STUDY_LOUNGE` with a see-through `glass` floor peek window and bookshelf nook, and `SKY_CONSERVATORY` with scenic lounge chairs) plus ceiling leaf/vine/hanging-lantern foliage (`addInteriorCanopyFoliage`), while reserving central trunk/ladder shafts and south doorway corridors.
  - Added 2 unit tests in `ComposableArchitectureTest` (`interiorsMixCreativeThemesAndBasicStarterLayoutsAcrossSeeds` and `treehouseInteriorsIncludeNatureDetailsAndKeepCentralHubOpen`) and aligned `TraitAndChatbotAndDetailingTest` for multi-color beds (`_bed`).
- **Verification**:
  - `./gradlew remapJar test --tests "*Test" --tests "!LiveOllamaIntegrationTest"`: **`62` unit tests passed (`0` failures, `0` skipped)** and `remapJar` built cleanly.
  - `./gradlew runServer --no-daemon`: verified all **`162` palette block IDs** on startup, compiled `modern_villa` (`2067` blocks) and `treehouse` (`1837` blocks), planned & built `'Rustic Mangrove Canopy House'` (`1818` blocks -> undone `1518` blocks) and `'Sleek Mangrove Modern Villa'` (`1953` blocks) with `qwen2.5:7b` and **`0` blockstate warnings or errors**.
  - `./gradlew runClient --no-daemon`: verified **`Minecraft AI Builder initialized (client)`** (`BUILD SUCCESSFUL`).
- **Known issues**:
  - None.

## In-Game Chatbot (/chatbot), Trait Classifier, UI Enhancements & Door/Pool/Interior Fixes
- **Date**: 2026-12-16
- **What was done**:
  - **Visual & Spatial Bug Fixes (from in-game screenshots)**:
    - `ProDetailing` now protects door corridors (`Openings.primaryDoors`), restricts window shutters/flower boxes to non-door walls, places brick chimneys & modern pools exclusively on non-door walls, and clears `air` above pool basins so terrain grass never leaks into water.
    - `WingAndPorchGenerator` creates matching upper deck doorways when elevated porches (`elevationY > 0`) meet house walls and clears staircase headspace.
    - `Walls` automatically adds panoramic floor-to-ceiling `glass_pane` curtain bands across both ground and upper stories of `modern` builds instead of blank flat walls.
    - `Interior` now uses spaced corner/perimeter zoning (`carpet`/`table` center anchors + multi-story upstairs bedroom/study placement).
  - **Keyword/Trait Clustering (`PromptTraitClassifier`)**:
    - Implemented pure-Java weighted nearest-centroid & decision-tree trait classifier over synonym clusters (`treehouse`, `modern`, `cabin`, `house`, `hillside`, `wraparound`, `spiral`, `ladder`, `nature`, `cozy`, `pool`, `glass_balcony`, `sizeTier`) with negation handling (`"without pool"`), wired into `PlanPipeline`, `BuildVariation.enforcePromptIntent`, and `TemplateFallback`.
  - **Agent UI Upgrades (`AgentScreen`, `AgentSessionState`, `AiBuilderClient`)**:
    - Added **`[X]` Clear Prompt** button next to the prompt box.
    - Added pre-plan **Size Metrics controls** (`Size: [S|M|L]` and `W: [-][+]` / `D: [-][+]`) sent via `PlanRequestPayload`.
    - Added **`[Give Blocks]`** and safe two-click **`[Clear Inv]`** inventory buttons (plus `/ai kit` & `/ai clearinv` commands in `AiBuilderMod` backed by `PlacementManager.giveUsedBlocksToPlayer` & `clearPlayerInventory`).
  - **Interactive In-Game Chatbot (`/chatbot`, `ChatbotScreen`, `ChatbotPlanner`, `ChatbotManager`)**:
    - Added `ChatbotRequestPayload`, `ChatbotResponsePayload`, `InventoryActionPayload`, and client `/chatbot` / `/chatbot <message>` commands plus `[Chat]` button in `AgentScreen`.
    - Supports editing BOTH the player's last AI-generated build (`OllamaBackend.refinePlan`) AND any nearby player-built or existing structure (`REPLACE_BLOCK`, `CLEAR_BLOCKS`, `ADD_LANTERNS`, `ADD_STAIRS_UP`, `ADD_FENCE_PERIMETER`, `ADD_DOORWAY`, `UNDO`, `GIVE_USED_BLOCKS`) with deterministic fallback and full `UndoStack` (`U` / `/ai undo`) support.
  - Added `TraitAndChatbotAndDetailingTest` (`3` tests).
- **Verification**:
  - `./gradlew remapJar test --tests "*Test" --tests "!LiveOllamaIntegrationTest"`: **`60` unit tests passed (`0` failures, `0` skipped)** and `remapJar` built cleanly.
  - `./gradlew runClient --no-daemon`: launched MC `1.21.1` cleanly (`CLIENT_INIT_OK=True`).
  - `./gradlew runServer --no-daemon`: planned & built `'Rustic Mangrove Hillside Cabin'` (`1905` blocks, `0` warnings) and restored `1505` blocks via `ai undo`.
- **Known issues**:
  - None.

## Pro-Builder Composable DSL v2 — Treehouses, Multi-Wing Houses, Cabins & Modern Villas
- **Date**: 2026-12-16
- **What was done**:
  - Extended `palettes.json` & `Palettes` (`105` verified MC `1.21.1` blocks) with leaves (`oak_leaves`, `azalea_leaves`, `flowering_azalea_leaves`, `cherry_leaves`, `spruce_leaves`, etc.), chains, lanterns, campfires, bricks, trapdoors, fences, flower pots/azaleas, and modern concrete/quartz/glass blocks.
  - Extended `BuildPlan`, `PlanSchema`, and `PlanValidator` with backward-compatible composable records: `WingSpec` (L-wings, cantilevered modern glass terraces), `PorchSpec` (elevated wraparound stilt decks + wide staircases), `TreeSpec` & `BranchPod` (sculpted trunks, flared roots, central ladders or exterior spiral stairs, diagonal branch rooms, octagonal/rect pods, bridges, hanging chain chests), and `DetailSpec` (`proudFrame`, `windowShutters`, `flowerBoxes`, `chimney`, `weatheredStone`, `skylight`, `pool`).
  - Added `TreehouseGenerator`, `WingAndPorchGenerator`, `ProDetailing`, and leaf-canopy styles (`leaf_cone`, `leaf_dome`, `leaf_umbrella`) in `RoofGenerators` + `PlanCompiler`.
  - Added `treehouse.json` and `modern_villa.json` templates in `TemplateLibrary` + `TemplateFallback`, updated `BuildVariation` (added `enforcePromptIntent` and composable treehouse/modern/porch/wing preservation), and updated `Prompts.PLANNER_SYSTEM` with pro-builder few-shot examples modeled after the 16 user reference screenshots (`house1..3`, `modernhouse1..4`, `hillsidecabin1..2`, `cabin3..4`, `treehouse1..5`).
  - Added `ComposableArchitectureTest` (`3` tests) covering treehouse trunk/branch/ladder/canopy compilation, spiral cherry treehouse canopies, modern villas with pools, and prompt-intent enforcement.
- **Verification**:
  - `./gradlew remapJar test --tests "*Test" --tests "!LiveOllamaIntegrationTest"`: **`57` unit tests passed (`0` failures, `0` skipped)** and `remapJar` succeeded.
  - `./gradlew runServer --no-daemon`: verified all `105` palette blocks exist in `BuiltInRegistries.BLOCK`; live `qwen2.5:7b` planned `'Mystic Mangrove Treehouse'` (`1932` blocks, `LLM_FIRST_TRY`) and `'Mangrove Modern Retreat'` (`2217` blocks, `VALID (warnings: [])`), both placed and undone cleanly with zero block warnings.
  - `./gradlew runClient --no-daemon`: launched MC `1.21.1` cleanly (`CLIENT_INIT_OK=True`).
- **Known issues**:
  - None.

## Milestone 10 & Build Uniqueness — Polish, Config Reload, and >= 20% Per-Execution Variation
- **Date**: 2026-12-11
- **What was done**:
  - Implemented per-execution **Build Uniqueness** (`>= 20%` block-level difference across separate executions even at identical Minecraft seed and coordinates):
    - Added optional `variationHint` in `SiteContext` and creativity temperature boost on `OllamaBackend.plan` + `Prompts.PLANNER_SYSTEM`.
    - Added `dev.you.aibuilder.plan.BuildVariation` (`nextExecutionSeed`, `promptVariationHint`, validator-safe `diversify` across footprint `+-2`, orientation swap, roof style/overhang/ridge, floor height, biome allowlist material swaps, door/window rotation, interior shuffle, `RecentBuildHistory`, and `ensureUnique` targeting `minUniquenessRatio = 0.20`).
    - Added `dev.you.aibuilder.compile.ExteriorDetails` (`PlanCompiler.compile(..., designSeed)` adds seeded chimney stacks, entrance porches/awnings/steps, corner buttresses/planters, lanterns, and side storage nooks) while preserving zero-seed deterministic golden behavior.
    - Integrated `PlanPipeline.generateUnique(...)` into `AiBuilderMod` async builds with `TerrainAdapter.adaptPlan` preserved.
  - Implemented **Milestone 10 (Polish & Config)**:
    - Added `dev.you.aibuilder.config.AiBuilderConfig` (`config/aibuilder.json` loader/creator with Section 15 defaults, partial-JSON merge, range clamping, and clean malformed-JSON errors).
    - Added `ConfigSyncPayload` (`S->C` in `AiBuilderPackets`), `PlacementManager.setBlocksPerTick(...)`, `/ai config reload` command in `AiBuilderMod`, startup & join config sync, and live client updates (`OLLAMA_BACKEND`, `SUGGESTION_ENGINE`, `INTENT_INFERER`, `WorldGhostRenderer`).
    - Added `BuildVariationAndBudgetTest` (`3` tests covering independent singleplayer uniqueness `>= 20%`, `ExteriorDetails`, Tier-1 `< 5 ms` budget, and `2,000`-ghost partitioning) and `AiBuilderConfigTest` (`2` tests).
    - Added manual regression checklist at `testing/checklist.md`.
- **Deviations from spec**:
  - Added `build.minUniquenessRatio` (default `0.20`) and `autocomplete.idleIntentMs` to `config/aibuilder.json` alongside all Section 15 keys, plus optional `ExteriorDetails` step when `designSeed != 0L` so zero-seed `PlanCompiler` unit/golden tests stay deterministic.
- **Verification**:
  - `./gradlew remapJar test --tests "*Test" --tests "!LiveOllamaIntegrationTest"`: **`54` unit tests passed (`0` failures, `0` skipped)** and `remapJar` built cleanly.
  - `./gradlew runServer --no-daemon`: `ai config reload` succeeded; two back-to-back `ai build cozy cabin` runs at identical location planned distinct builds (`'Cozy Mangrove Cabin'` `2375` blocks and `'Modern Mangrove Cabin'` `1431` blocks, `minDiff=0.89` in `run/logs/aibuilder.log`) with zero block-parse warnings; both undone cleanly (`1885` and `826` blocks restored).
  - `./gradlew runClient --no-daemon`: launched Minecraft `1.21.1` client (`CLIENT_INIT_OK=True`).
- **What is next**:
  - Core v1 milestones `0`–`10` + build uniqueness complete. Ready for optional Milestone 11 stretch goals (survival-mode materials gathering, Mineflayer bot, multiplayer hardening, style memory) if desired.
- **Known issues**:
  - Graphical singleplayer playtesting of HUD/ghosts/keybinds (`testing/checklist.md`) awaits an interactive desktop GUI session.

## Milestone 9 — Autocomplete T2
- **Date**: 2026-12-11
- **What was done**:
  - Implemented `dev.you.aibuilder.track.IntentInferer`: triggers async `OllamaBackend.inferIntent(RecentBlocks)` (`20s` timeout) on a daemon worker after `>= 1000ms` idle with `>= 3` placements when Tier 1 lacks high-confidence (`>= 0.85`) matches, caches results per `StructureBounds` (`DEFAULT_MATERIAL_BOUND_DELTA = 2`, `DEFAULT_MATERIAL_COUNT_DELTA = 6`), logs latency/outcomes via `LlmLog`, and discards stale responses whenever structure mutations bump the generation counter.
  - Added `IntentPredictor` in `dev.you.aibuilder.track.predictors` to generate Tier-2 intent-assisted suggestions (`roof_gable`, `roof_hip`, `wall`, `tower`, `column`, `stairs`) within safe `ScopeCaps` & `WorldQuery` bounds when Tier 1 geometry alone is ambiguous.
  - Extended `PredictionContext`, `SuggestionEngine`, and `LinePredictor` with `BuildIntent` bias & automatic bounds-change invalidation.
  - Wired `IntentInferer` into `AiBuilderClient` (returning async results via `Minecraft.execute(...)` with zero game-thread stalls) and displayed optional AI intent badges (`(AI: <kind>)`) in `AgentSessionState` / `ProgressHud`.
  - Added `IntentInfererAndPredictorTest` (`3` tests covering idle delay, high-confidence skip, bounds caching, stale discard, fail-soft error handling, and roof/tower suggestion unlocks) plus `liveInferIntentClassifiesWallAndRoof` in `LiveOllamaIntegrationTest`.
- **Deviations from spec**:
  - None.
- **Verification**:
  - `./gradlew test --tests "*Test" --tests "!LiveOllamaIntegrationTest"`: `49` unit tests passed (`0` failures, `0` skipped).
  - `./gradlew test --tests "dev.you.aibuilder.llm.LiveOllamaIntegrationTest.liveInferIntentClassifiesWallAndRoof"`: passed via `qwen2.5:7b` (`kind=wall axis=x len=6 w=1 conf=0.90 elapsed=1487ms`).
  - `./gradlew runClient --no-daemon`: launched Minecraft `1.21.1` client (`CLIENT_INIT_OK=True`).
- **What is next**:
  - **Build Uniqueness (`>= 10-20%` per-execution difference)**: Add per-execution variation seed through `PlanPipeline` / `SiteContext` / `TemplateFallback` and seeded structural/architectural variations in `PlanCompiler`, plus JUnit diff check verifying `>= 10-20%` block difference across repeated runs on the same seed/coords.
  - **Milestone 10 (Polish)**: `AiBuilderConfig` (`config/aibuilder.json`), `/ai config reload`, error message polish, performance budget audit, and `testing/checklist.md`.
- **Known issues**:
  - Live interactive keyboard/mouse playtesting of Tier-2 pause inference inside a graphical singleplayer session requires manual playtesting.

## Milestone 8 — Autocomplete T1
- **Date**: 2026-12-11
- **What was done**:
  - Implemented pure-Java `dev.you.aibuilder.track` package: `PlacedBlock`, `ScopeLevel` (`COLUMN<=16`, `ROW<=24`, `LAYER<=64`, `SECTION<=160` + `ScopeCaps` truncation), `Suggestion`, `WorldQuery`, `PlacementTracker` (64-block sliding window, 5-minute active `StructureBounds`, compact 3D `RecentBlocks` snapshot), and `SuggestionEngine` (`80ms` debounce, `>= 0.6` confidence filter, look/distance/break/solid/protected/build-height safety guards).
  - Implemented all 5 Tier-1 rule-based predictors in `dev.you.aibuilder.track.predictors`: `BlockStateUtil`, `LinePredictor` (horizontal rows & vertical columns), `PeriodicPredictor` (constant-stride posts/beams/windows), `StairRowPredictor` (diagonal roof slope to ridge + `ROW`/`SECTION` scope toggle), `MirrorPredictor` (center-axis reflection + directional property flip), and `FillPredictor` (enclosed planar BFS fill for floors/walls with corner-closing diagonal seed support).
  - Added `SuggestionAcceptPayload` (`C->S`) in `AiBuilderPackets` with server-side validation in `PlacementManager.handleAcceptSuggestion` (scope cap, reach distance, build height, loaded chunk, non-admin block allowlist, replaceable cell re-check, and `BatchId`/`UndoStack` integration so `U` / `/ai undo` reverses autocomplete batches).
  - Added `ClientWorldQuery`, `UseBlockCallback` + `AttackBlockCallback` placement/break watches, autocomplete ghost rendering (`GhostOwner.SUGGESTION`) in `AiBuilderClient`, bottom suggestion/scope pill in `ProgressHud` / `AgentSessionState`, and keybinds `P` (Accept), `O` (Dismiss), `[` / `]` (Shrink/Grow Scope), `J` (Toggle) in `en_us.json`.
  - Added `PlacementTrackerTest` and `PredictorsAndEngineTest` (45 unit tests total across all non-LLM JUnit suites).
- **Deviations from spec**:
  - None; Tier-2 LLM `IntentInferer` and ambiguity bias wiring remain for Milestone 9 as planned.
- **Verification**:
  - `./gradlew remapJar test --tests "*Test" --tests "!LiveOllamaIntegrationTest"`: all unit tests passed (`0` failures, `0` skipped) and `remapJar` succeeded.
  - `./gradlew runClient`: launched Minecraft `1.21.1` client (`CLIENT_INIT_OK=True`), verified common/server & client initialization, 72 palette blocks, keybinds, HUD, and packet registration cleanly.
- **What is next**:
  - **Milestone 9 (Autocomplete T2)**: Implement `IntentInferer` (async idle trigger after ~1s post-burst, 16x12x16 3D grid encoding from `PlacementTracker.snapshot`, cache keyed by structure bounds, `OllamaBackend.inferIntent` 20s timeout, predictor confidence bias, stale-result discard).
  - **Planned feature (before/with Milestone 10)**: Deterministic/LLM **Build Uniqueness** (>= 10–20% variation across executions at identical seed & coordinates via prompt entropy + architectural style/detail/wing/porch/chimney/window-rhythm variation seeds + automated block-diff test).
- **Known issues**:
  - Live interactive keyboard playtesting (`P`/`O`/`[`/`]`/`J` while placing blocks in a singleplayer world) requires manual GUI testing.

## Milestone 7 — Seed finder
- **Date**: 2026-12-11
- **What was done**:
  - Cloned Cubiomes (`MC_1_21_1`) into `tools/cubiomes-cli/cubiomes` and implemented multi-threaded C CLI `tools/cubiomes-cli/main.c` + `Makefile` per Section 11.1 contract (`--mc`, `--start`, `--count`, `--query`, `--threads`, streaming JSON lines on stdout, `{"error":"..."}` on stderr, early 48-bit structure pre-filtering, `estimateSpawn`, `isViableStructurePos`, stronghold & biome lookup, diversity/closeness scoring).
  - Implemented pure-Java `dev.you.aibuilder.seed`: `SeedResult`, `SeedQueryValidator` (known structures/biomes validation + pinned `1.21.1` enforcement + keyword fallback parser), `SeedSearch` (subprocess streaming + `destroyForcibly()` cancellation), and `SeedSearchPipeline` (`parseSeedQuery` -> `cubiomes-cli` -> `explain` pitches).
  - Added `SeedSearchRequestPayload` (C->S) and `SeedResultPayload` (S->C) in `AiBuilderPackets`, `/ai seeds <text>` (plus `/ai seeds cancel`) in `AiBuilderMod`, and `[Seeds]` + streamed seed results display in `AgentSessionState`, `AgentScreen`, and `AiBuilderClient`.
  - Added JUnit 5 tests in `SeedQueryValidatorTest` and `SeedSearchTest` (real `cubiomes-cli` execution, unsupported version refusal, fallback pipeline).
- **Deviations from spec**:
  - Gitignored compiled binary/object files (`tools/cubiomes-cli/cubiomes-cli`, `*.o`, `*.a`) while tracking `main.c`, `Makefile`, and `cubiomes/` C sources so `make -C tools/cubiomes-cli` builds reproducibly on any machine.
- **Verification**:
  - `make -C tools/cubiomes-cli`: compiled cleanly with `-O3 -Wall -Wextra`; CLI benchmarked on `1.21.1` and verified `exit=1` error on unsupported version `99.9`.
  - `./gradlew remapJar test --tests "*Test" --tests "!LiveOllamaIntegrationTest"`: all unit + `cubiomes-cli` subprocess tests and `remapJar` passed.
  - `./gradlew runServer`: `ai seeds desert village near mountains within 500 blocks` parsed via `qwen2.5:7b` (`4.0s`), searched via `cubiomes-cli`, and returned 5 ranked `1.21.1` seeds with coordinates and LLM pitches (`11.5s` total).
- **What is next**:
  - **Milestone 8 (Autocomplete T1)**: Implement client-side `PlacementTracker` (`window` of 64 placements, active structure bounds), `Suggestion`, `ScopeLevel` (`COLUMN`, `ROW`, `LAYER`, `SECTION` with hard caps), `LinePredictor`, `PeriodicPredictor`, `StairRowPredictor`, `MirrorPredictor`, `FillPredictor`, `SuggestionEngine` (confidence >= 0.6, 50-100ms debounce), keybinds (`P`, `O`, `[`, `]`, `J`), and `SuggestionAcceptPayload` server re-validation + `BatchId` undo.
- **Known issues**:
  - None.

## Milestone 6 — Scouting
- **Date**: 2026-12-11
- **What was done**:
  - Implemented pure-Java `dev.you.aibuilder.scout` package: `TerrainClass`, `SurfaceSample`, `SampleGrid` (chunk-indexed cache + invalidation), `SiteSampler` (step-aligned chunked column-slice scanner), `StructureLocator` (village overlap rejection, proximity formatting, portal support), `Plot`, `SiteScorer` (Section 10.2 normalized penalty/bonus formula, lava/water/village hard-rejects, >=12-block non-maximum suppression, downhill/structure orientation), and `TerrainAdapter` (cut/fill leveling vs stilts/pilings + `SiteContext` builder).
  - Upgraded `FoundationGenerator.levelAndFill` for cut-and-fill mound clearing & low-cell fill.
  - Implemented `ScoutManager` in `dev.you.aibuilder.mc`: chunked `END_WORLD_TICK` scanning (`256` columns/tick), chunk sample caching, singleplayer village/ruined-portal lookup + Nether portal block scan, off-thread `SiteScorer` ranking, and particle column beacons (`HAPPY_VILLAGER` / `END_ROD`).
  - Added `ScoutRequestPayload` (C->S) and `ScoutResultPayload` (S->C) in `AiBuilderPackets`, `/ai scout [radius]` in `AiBuilderMod`, multi-box blue outline rendering in `GhostSet` / `WorldGhostRenderer`, and `[Scout]` + top-3 plot picker buttons in `AgentScreen` / `AgentSessionState` / `AiBuilderClient`.
  - Added `SiteScorerTest` and `SiteSamplerAndAdapterTest`.
- **Deviations from spec**:
  - In singleplayer, `ScoutManager` uses `ServerLevel.findNearestMapStructure` + loaded Nether portal probing directly until `tools/cubiomes-cli` is built in Milestone 7.
- **Verification**:
  - `./gradlew test --tests "*Test" --tests "!LiveOllamaIntegrationTest"` and `dev.you.aibuilder.scout.*` passed all unit tests.
  - `./gradlew runServer`: `ai scout 32` returned 3 ranked, well-separated `wetland` plots (`Score 79`, `Score 75`, `Score 65`) with `stilt house` recommendations in `minecraft:mangrove_swamp` and cleanly shut down.
- **What is next**:
  - **Milestone 7 (Seed finder)**: Clone/build Cubiomes and `tools/cubiomes-cli` (C CLI per Section 11.1 contract), implement `seed/` (`SeedSearch`, `SeedResult`, subprocess streaming worker with cancellation), `parseSeedQuery`, `explain`, `/ai seeds <text>`, and `SeedSearchRequest`/`SeedResult` packets + UI integration.
- **Known issues**:
  - None.

## Milestone 5 — Agent UI
- **Date**: 2026-12-11
- **What was done**:
  - Extended `PlacementQueue` with `enqueueSteps(...)` and `ProgressListener` emitting `STEP_STARTED`, `STEP_DONE`, `BUILD_DONE`, and `BUILD_CANCELLED` (mid-build `cancelBatch` support).
  - Extended `PendingPreviewStore` and `AiBuilderPackets` with `PlanRequestPayload` (C->S), `RecompilePlanPayload` (C->S), `UndoRequestPayload` (C->S), `BuildProgressPayload` (S->C), and `planJson` / `statusNote` in `PlanPreviewPayload`.
  - Updated `PlacementManager` and `AiBuilderMod` to stream step progress to the client, cancel active builds mid-flight, and recompile quick edits (`width`, `depth`, `roofStyle`, `buildStyle`) without re-invoking the LLM.
  - Implemented `dev.you.aibuilder.ui`: pure-Java `AgentSessionState`, IDE-style `AgentScreen` (prompt input, `[Plan]`, `[Confirm]`, `[Regen]`, `[Edit]` quick-field recompile, `[JSON]` viewer, `[Cancel]` for preview or mid-build, `[Undo]`, live `[ ]`/`[*]`/`[x]`/`[!]` step list), and `ProgressHud` (`HudRenderCallback`).
  - Wired `K` (`Open AI Agent UI`), `U` (`Undo Last AI Build`), `/aiui`, and lang entries in `src/main/resources/assets/aibuilder/lang/en_us.json`.
  - Added JUnit 5 tests in `AgentSessionStateTest` and `PlacementQueueTest` (`emitsStepProgressEventsAndCancelEventMidBuild`).
- **Deviations from spec**:
  - Client command to open the screen is `/aiui` (alongside key `K`), avoiding conflict with server `/ai <subcommand>` dispatch.
- **Verification**:
  - `./gradlew build --no-daemon`: compiled `main`, `client`, `test`, passed all JUnit 5 tests (including `LiveOllamaIntegrationTest`), and packaged `remapJar`.
  - `./gradlew runClient`: launched Minecraft `1.21.1` with common/client entrypoints, keybinds, HUD, and all networking payloads cleanly (`0` errors in `run/logs/latest.log`).
  - Pushed commits to `https://github.com/Insight14/Minecraft-Auto-Build`.
- **What is next**:
  - **Milestone 6 (Scouting)**: Implement `scout/` (`SiteSampler`, `SiteScorer`, `Plot`, `TerrainClass`, `StructureLocator` stub/Cubiomes hook), chunked surface sampling, terrain adaptation (cut/fill leveling + stilts/pilings + orientation), `ScoutRequest`/`ScoutResult` packets, particle/blue-outline markers, and `AgentScreen` plot selector.
- **Known issues**:
  - None.

## Milestone 4 — LLM planner
- **Date**: 2026-12-11
- **What was done**:
  - Implemented `dev.you.aibuilder.llm`: `PlannerBackend` interface, `PlannerException`, `SiteContext`, `BuildIntent`, `SeedQuery`, `RecentBlocks`, `Prompts` (with `PLANNER_SYSTEM` + 3 few-shot examples, `INTENT_SYSTEM`, `SEEDQUERY_SYSTEM`, `EXPLAIN_SYSTEM`), `OllamaBackend` (`java.net.http.HttpClient`, JSON-schema `format` structured output, `temperature: 0.3`, `num_ctx: 8192`, timeouts, friendly connection-refused errors), `TemplateFallback` (nearest template selection + plot/palette/opening scaling), `LlmLog` (`logs/aibuilder.log` summary/timing writer), and `PlanPipeline` (plan -> validate -> 1 correction retry -> scaled template fallback).
  - Wired async `/ai build <description>` (runs `PlanPipeline` off the game thread via daemon `aibuilder-llm-*` worker pool, returns via `server.execute(...)`, sends `PlanPreviewPayload` to player clients or enqueues directly from server console) and `/ai debug` (toggles debug mode and dumps last plan JSON + validation output) in `AiBuilderMod`.
  - Added JUnit 5 tests (`TemplateFallbackTest`, `PlanPipelineTest` with mock HTTP server + connection-refused test) and live Ollama integration test (`LiveOllamaIntegrationTest`).
- **Deviations from spec**:
  - None; full site scouting (`SiteSampler` / `SiteScorer`) comes in Milestone 6, so Milestone 4 populates `SiteContext` from a lightweight 9-point heightmap/biome/time-of-day check around the target plot.
- **Verification**:
  - `./gradlew build --rerun-tasks`: passed all unit tests plus `LiveOllamaIntegrationTest` (`3/3` prompts — `cozy cabin`, `desert house with courtyard`, `small medieval watchtower` — passed `LLM_FIRST_TRY` in ~18-20s with `qwen2.5:7b`).
  - `./gradlew runServer`: `ai build cozy cabin` planned `'Cozy Mangrove Cabin'` (`LLM_FIRST_TRY` in `15.7s`), compiled & built 1,145 blocks, logged to `run/logs/aibuilder.log`, dumped JSON/validation via `ai debug`, and restored 823 modified blocks via `ai undo`.
- **What is next**:
  - **Milestone 5 (Agent UI)**: Inspect Minecraft `Screen` / `EditBox` / `Button` / `GuiGraphics` APIs; add `AgentScreen` (key `K` or `/ai` client screen), streaming step progress packets (`BuildProgressPayload`: `STEP_STARTED`, `STEP_DONE`, `STEP_FAILED`, `BUILD_DONE`, `BUILD_CANCELLED`), live progress HUD, and quick plan JSON field edits + recompile without calling the LLM again.
- **Known issues**:
  - Cold/first `qwen2.5:7b` calls with `num_ctx=8192` take ~15-20s on this 16 GB machine (just over the 15s typical target; configurable via `numCtx` in Milestone 10).

## Milestone 3 — DSL + compiler
- **Date**: 2026-12-11
- **What was done**:
  - Implemented pure-Java DSL records (`BuildPlan`, `Footprint`, `Foundation`, `Floor`, `Roof`, `Opening`), `PlanSchema` (JSON round-trip + JSON Schema generator), `PlanValidator` (Section 6.1 limits: footprint `[5, 31]`, floors `[1, 4]` / height `[3, 6]` / total `<= 24`, registry + allowlist + stairs-only-on-roof check, openings door/window/corner/wall-length rules, roof overhang `[0, 2]` + gable longer-side ridgeAxis check, interior allowlist + capacity, block cap), and `TemplateLibrary` in `dev.you.aibuilder.plan`.
  - Shipped all 7 fallback template JSON plans (`cottage`, `cabin`, `farmhouse`, `longhouse`, `watchtower`, `desert_house`, `stilt_house`) in `src/main/resources/templates/`.
  - Implemented data-driven `src/main/resources/palettes.json` (all 8 biome families + `rustic`, `medieval`, `modern` style overrides) and `Palettes` loader, plus startup block-registry verification (`72` palette block IDs verified against `BuiltInRegistries.BLOCK`).
  - Implemented pure-Java compiler pipeline in `dev.you.aibuilder.compile`: `Facing` (coordinate + state property rotation), `Step`, `Blueprint`, `FoundationGenerator`, `Walls`, `Floors`, `Openings`, `RoofGenerators` (`gable` per Section 8.3, `hip`, `shed`, `flat`), `Interior`, and `PlanCompiler`.
  - Wired `/ai compile <template>` in `AiBuilderMod` and `PlacementManager` (sends ghost preview to client or queues directly on console).
  - Added JUnit 5 unit and golden tests: `PlanSchemaTest`, `PlanValidatorTest`, `PalettesTest`, `RoofGeneratorsTest` (full `W in {5,6,7,9}`, `D in {5,7,9}`, `o in {0,1}` gable symmetry/gap/support matrix + hip/shed/flat), and `PlanCompilerTest`.
- **Deviations from spec**:
  - Shipped all 7 `templates/*.json` files in Milestone 3 (ahead of Milestone 4 fallback) so compiler and golden tests cover all structural archetypes (`gable`, `hip`, `shed`, `flat`, `stilts`, multi-story).
- **Verification**:
  - `./gradlew build --rerun-tasks`: all JUnit 5 tests passed and `remapJar` succeeded.
  - `./gradlew runServer`: verified `72` palette block IDs exist in `BuiltInRegistries.BLOCK`; compiled and built `cottage` (707 blocks), `farmhouse` (2,595 blocks), and `stilt_house` (1,220 blocks) in `minecraft:mangrove_swamp` and undid all 3 batches cleanly with zero block-parse warnings.
- **What is next**:
  - **Milestone 4 (LLM planner)**: Implement `llm/` (`PlannerBackend`, `OllamaBackend`, `Prompts`, `SiteContext`, `BuildIntent`, `SeedQuery`), server-side `SiteSampler` stub/context builder, retry-on-validation-error + template fallback scaling, `/ai build <text>`, and `logs/aibuilder.log` request/response logging.
- **Known issues**:
  - None.

## Milestone 2 — Ghost preview
- **Date**: 2026-12-11
- **What was done**:
  - Defined Fabric `CustomPacketPayload` codecs & registry in `dev.you.aibuilder.net.AiBuilderPackets`: `PlanPreviewPayload` (S->C), `ClearPreviewPayload` (S->C), `ConfirmBuildPayload` (C->S), and `CancelBuildPayload` (C->S).
  - Added pure-Java `PendingPreviewStore` in `dev.you.aibuilder.place` and wired `/ai preview`, `ConfirmBuildPayload`, and `CancelBuildPayload` handlers in `PlacementManager` and `AiBuilderMod`.
  - Isolated ghost rendering behind `GhostRenderer` interface in `dev.you.aibuilder.render`, backed by `GhostSet`, `GhostBounds`, `GhostEntry`, `GhostOwner`, `GhostTint`, `GhostCuller` (16x16x16 spatial bucketing + distance culling), and `WorldGhostRenderer` (batched static `VertexBuffer` VBOs per bucket, frustum + 64-block distance culling, full-bright green translucent tint for empty/replaceable targets, red/orange tint for replacements/clearing, polygon offset + slight scale to avoid z-fighting, thin bounding-box outline, and instant clear).
  - Registered client receivers, `/aiconfirm` and `/aicancel` client commands, and clickable `[Confirm Build]` / `[Cancel]` chat actions in `AiBuilderClient`.
  - Updated `build.gradle` test classpath to include `sourceSets.client.output` and added `PendingPreviewStoreTest` and `GhostSetAndCullerTest`.
- **Deviations from spec**:
  - Added `/ai preview` alongside Milestone 1's `/ai test` plus client commands `/aiconfirm` and `/aicancel` (wired to clickable chat links) to drive `ConfirmBuildPayload` / `CancelBuildPayload` before Milestone 5's `AgentScreen` exists.
- **Verification**:
  - `./gradlew build --rerun-tasks`: compiled `main`, `client`, and `test`, passed all 10 JUnit 5 tests, and packaged `remapJar`.
  - `./gradlew runClient`: launched Minecraft `1.21.1` client and verified both entrypoints, networking payload registration, and `WorldGhostRenderer` registration loaded without errors.
  - Note: visual in-world rendering of `/ai preview`, `[Confirm Build]`, and `[Cancel]` in a live singleplayer session requires interactive GUI playtesting.
- **What is next**:
  - **Milestone 3 (DSL + compiler)**: Implement `plan/` records (`BuildPlan`, `Footprint`, `Foundation`, `Floor`, `Roof`, `Opening`), `PlanSchema`, `PlanValidator`, `resources/palettes.json`, `compile/` (`PlanCompiler`, `Walls`, `Openings`, `Interior`, `RoofGenerators` including gable/hip/shed/flat, `Step`, `Blueprint`), and comprehensive JUnit + golden tests.
- **Known issues**:
  - None.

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
