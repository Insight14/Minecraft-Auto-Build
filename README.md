<p align="center">
  <img src="assets/banner.svg" alt="Minecraft AI Builder: Describe it. Scout it. Build it." width="100%">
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

> **Status:** active development. Placement, ghost preview, build planning, local Ollama planning, and the agent UI are implemented. Scouting and seed discovery are the next milestones.

<p align="center">
  <img src="assets/preview.svg" alt="Minecraft AI Builder in-game planning preview" width="100%">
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
| Tests | JUnit 5 for compiler, validators, scoring, and predictors |
| Reference projects | Litematica (ghost rendering), WorldEdit (placement patterns), GDMC (generative building) |

## Getting started

### Prerequisites

- JDK 21 and Git
- Minecraft Java Edition 1.21.1
- [Ollama](https://ollama.com) with an instruct model pulled
- Gradle wrapper (included)

### Run in development

```bash
git clone https://github.com/Insight14/Minecraft-Auto-Build.git
cd Minecraft-Auto-Build
./gradlew genSources
./gradlew test
./gradlew runClient
```

Start Ollama before using AI features:

```bash
ollama serve
ollama pull qwen2.5:7b
```

## Commands and keys

| Command | What it does |
|---|---|
| `/ai build <text>` | Plan, preview, confirm, and build |
| `/ai scout [radius]` | Rank build sites near you |
| `/ai seeds <text>` | Find seeds from a description |
| `/ai undo` | Undo the last AI batch |
| `/aiui` | Open the AI agent screen |

| Key (rebindable) | Action |
|---|---|
| `P` | Accept the ghost suggestion |
| `O` | Dismiss it |
| `[` / `]` | Shrink / grow suggestion scope |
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
- [ ] 6. Site scouting and terrain adaptation
- [ ] 7. Seed finder
- [ ] 8. Autocomplete, rule-based tier
- [ ] 9. Autocomplete, LLM intent tier
- [ ] 10. Polish and performance pass
- [ ] 11. Survival materials and multiplayer hardening

## Project layout

```text
assets/                 README artwork
docs/                   build spec, versions, progress log
src/main/java/          plan, compile, place, LLM, network
src/client/java/        rendering, tracking, UI
src/test/java/          JUnit tests
src/main/resources/     Fabric metadata, palettes, templates
```

## Contributing and license

This is a personal project. The license is not chosen yet; add a `LICENSE` file before publishing.
