# Manual Regression Checklist (Minecraft AI Builder 1.21.1)

Run this checklist across a **flat superflat** world, **hilly/forest** world, **desert** world, and **swamp/mangrove** world before cutting a release.

## Setup & Config (Milestone 0 & 10)
- [ ] Launch client cleanly (`./gradlew runClient`) with Fabric Loader `0.20.1` and MC `1.21.1`.
- [ ] Verify Ollama is running (`http://localhost:11434/api/tags` lists `qwen2.5:7b`).
- [ ] Verify `config/aibuilder.json` is auto-created on first launch.
- [ ] Edit `blocksPerTick` or `ghostAlpha` in `config/aibuilder.json` and run `/ai config reload`; verify confirmation message and live behavior update.
- [ ] Stop Ollama temporarily and run `/ai build cozy cabin`; verify friendly fallback message without crashing.

## Placement & Undo (Milestone 1)
- [ ] Run `/ai test`; verify 7x7 cottage places layer-by-layer smoothly with zero frame hitches.
- [ ] Run `/ai undo` (or press `U`); verify all blocks restore cleanly to prior terrain.

## Ghost Preview & Agent UI (Milestones 2 & 5)
- [ ] Press `K` (or `/aiui`) to open `AgentScreen`.
- [ ] Enter `"cozy cabin"` and click `[Plan]`; inspect green translucent preview ghosts in daylight and at night (no z-fighting).
- [ ] Click `[Edit]` to adjust width/depth/roofStyle and verify instant preview recompile without calling Ollama again.
- [ ] Click `[Confirm]` and verify HUD/screen step checklist ticks off `[x]` live; test mid-build `[Cancel]` aborts remaining blocks cleanly.

## Build Uniqueness (Same Seed & Coordinates)
- [ ] On the same world seed and coordinates (or across two fresh singleplayer worlds with identical seed & spawn coords), run `/ai build cozy cabin` twice.
- [ ] Verify both builds respect biome palette/theme while differing visibly (>= 10-20% in footprint/roof/door wall/chimney/porch/nook/trim).
- [ ] Verify `/ai debug` prints full validated plan JSON and zero block-parse warnings in logs.

## Site Scouting & Terrain Adaptation (Milestone 6)
- [ ] Run `/ai scout 96` (or click `[Scout]` in `AgentScreen`); verify top 3 ranked plots display blue outline boxes and particle columns.
- [ ] Select Plot #1 in `AgentScreen`, build on sloped/wetland terrain, and verify foundation leveling or stilts extend down to solid ground.

## Seed Finder (Milestone 7)
- [ ] Click `[Seeds]` or run `/ai seeds desert village near mountains within 500 blocks`; verify ranked `1.21.1` seeds, coordinates, and build pitches stream in.
- [ ] Verify `/ai seeds cancel` aborts an active search cleanly.

## Autocomplete Tier 1 & Tier 2 (Milestones 8 & 9)
- [ ] Place 3+ identical blocks in a line or column; verify green ghost extension (`P` accepts, `O` dismisses, `[` / `]` shrink/grow `COLUMN`/`ROW`/`LAYER`/`SECTION`, `J` toggles autocomplete, `U` undoes accepted batch).
- [ ] Place 2+ diagonal roof stairs; verify roof row/slope ghost appears cleanly.
- [ ] Place an enclosed 5x5 plank ring; verify interior floor fill ghost appears.
- [ ] Build an ambiguous partial wall/tower/roof corner and pause ~1s; verify Tier-2 infers build intent (`AI: <kind>` badge in HUD pill) without stuttering the frame rate.
