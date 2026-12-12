<p align="center">
  <img src="assets/banner.png" alt="AI Builder: describe it, scout it, build it" width="100%">
</p>

<p align="center">
  <img alt="Minecraft" src="https://img.shields.io/badge/Minecraft-Java%201.21.1-5da130">
  <img alt="Fabric" src="https://img.shields.io/badge/Loader-Fabric-dbd0b4">
  <img alt="Java" src="https://img.shields.io/badge/Java-21-orange">
  <img alt="LLM" src="https://img.shields.io/badge/LLM-local%20(Ollama)-3ddc6a">
  <img alt="Status" src="https://img.shields.io/badge/status-in%20development-blue">
</p>

# Minecraft AI Builder

A Fabric mod that uses a **local LLM** to design, place, and autocomplete builds in Minecraft Java Edition. Tell it what you want, let it find a good spot, or just start building and let it finish the repetitive parts for you.

> **Status:** active development. The full build specification lives in `docs/`. Milestones 0–7 are implemented; build-assist autocomplete and final polish are next.

<p align="center">
  <img src="assets/preview.jpg" alt="Minecraft AI Builder overview" width="100%">
</p>

## Features

- **Autobuild agent.** Describe a house ("cozy spruce cabin with a balcony") or accept an AI suggestion based on biome, terrain, and nearby villages, outposts, portals, or strongholds. Confirm the preview and the agent builds it layer by layer with biome-appropriate blocks, showing an IDE-style step list as it goes.
- **Ghost autocomplete.** While you build by hand, the mod watches what you place and suggests the next unit (a column, a row, a roof section) as **green translucent blocks**. Press one key to accept. It never suggests the whole house.
- **Site scouting.** Scans a radius around you, scores candidate plots (flatness, water, trees, nearby structures), marks the best ones, and recommends a house for each.
- **Seed finder.** Describe the world you want ("desert village near mountains within 500 blocks of spawn"); Cubiomes searches seeds deterministically and the AI pitches build ideas for the top results.

## How it works

The LLM never writes block lists. It picks a style and parameters as a small JSON plan; deterministic Java code compiles, validates, previews, and places it. That keeps it fast, testable, and reliable with small local models.

```mermaid
flowchart LR
    A[Your request] --> B[Site scan]
    B --> C[Local LLM via Ollama]
    C --> D[Build plan JSON]
    D --> E[Validator and compiler]
    E --> F[Ghost preview]
    F -->|confirm| G[Placement queue]
    G --> H[House in the world]
    I[Your manual building] --> J[Pattern predictors]
    J --> K[Ghost suggestion]
    K -->|press P| G
```

Autocomplete has two tiers: instant rule-based predictors (lines, repeated spacing, stair rows, mirror symmetry, fills) and an optional async LLM step that infers what you are building (roof, wall, tower) after you pause.

## Tech stack

| Layer | Choice |
|---|---|
| Game / loader | Minecraft Java Edition 1.21.1, Fabric Loader + Fabric API |
| Language / build | Java (JDK 21), Gradle |
| LLM | Local model through [Ollama](https://ollama.com), JSON-schema constrained output |
| Seed search | [Cubiomes](https://github.com/Cubitect/cubiomes) wrapped as a small CLI |
| Tests | JUnit 5 for all logic (compiler, validators, scoring, predictors) |
| Reference projects | Litematica (ghost rendering), WorldEdit (placement patterns), GDMC (generative building) |

Version 1.21.1 was chosen because Fabric, Cubiomes, and Litematica all support it. Seeds only match worlds created on the same Minecraft version.

## Getting started

**Prerequisites**
- JDK 21+ and Git
- Minecraft Java Edition launcher with a 1.21.1 profile
- [Ollama](https://ollama.com) with a 7B to 14B instruct model pulled (`ollama pull qwen2.5:7b`)
- A C compiler (gcc or clang) and `make`, for the Cubiomes CLI

**Run in development**
```bash
git clone https://github.com/Insight14/Minecraft-Auto-Build.git && cd Minecraft-Auto-Build
./gradlew genSources      # generate readable Minecraft sources (once)
./gradlew runClient       # launch Minecraft with the mod
./gradlew test            # run unit tests
```

Make sure Ollama is running (`ollama serve`) before using AI features.

## Commands and keys

| Command | What it does |
|---|---|
| `/ai build <text>` | Plan, preview, confirm, and build |
| `/ai scout [radius]` | Rank build sites near you |
| `/ai seeds <text>` | Find seeds from a description |
| `/ai undo` | Undo the last AI batch |
| `/ai test` | Place the hardcoded debug house |
| `/ai preview` | Preview the debug house as ghosts |
| `/ai compile <template>` | Compile and preview a built-in template |
| `/ai debug` | Toggle plan JSON & validator dump |

| Key (rebindable) | Action |
|---|---|
| `P` | Accept the ghost suggestion |
| `O` | Dismiss it |
| `[` / `]` | Shrink / grow suggestion scope (column, row, layer, section) |
| `U` | Undo last AI batch |
| `K` | Open the agent screen |
| `J` | Toggle autocomplete |

## Roadmap

- [x] 0. Project setup and version pinning
- [x] 1. Placement engine with undo
- [x] 2. Ghost preview rendering
- [x] 3. Build plan format and compiler
- [x] 4. Local LLM planner with template fallback
- [x] 5. Agent screen with live step progress
- [x] 6. Site scouting and terrain adaptation
- [x] 7. Seed finder
- [ ] 8. Autocomplete, rule-based tier
- [ ] 9. Autocomplete, LLM intent tier
- [ ] 10. Polish and performance pass
- [ ] 11. Stretch: survival materials, multiplayer hardening

## Project layout

```
aibuilder/
  assets/                 README banner and artwork
  docs/                   build spec, VERSION.md, PROGRESS.md
  src/main/resources/     palettes.json and fallback house templates (JSON)
  src/main/java/...       plan, compile, place, llm, scout, seed, net
  src/client/java/...     rendering, tracking, predictors, UI
  src/test/java/...       JUnit tests
  tools/cubiomes-cli/     seed-search CLI (C)
```

## Contributing and license

See [LICENSE](LICENSE).
