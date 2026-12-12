# Pinned Versions

Do not upgrade mid-project without explicit review (see Spec Section 2 & 4).

| Component | Version / Tag | Notes |
| --- | --- | --- |
| Minecraft Java Edition | `1.21.1` | Pinned across Fabric, Cubiomes (`MC_1_21_1`), and Litematica reference |
| Fabric Loader | `0.20.1` | — |
| Fabric API | `0.116.19+1.21.1` | — |
| Fabric Loom | `1.15.5` | Supports Java 24 Gradle runtime |
| Mappings | Mojang Official (`loom.officialMojangMappings()`) | Fabric 1.21.1 template default |
| Gradle | `9.8.2` | Wrapper in `gradle/wrapper/` |
| JDK (host / target) | Host `24.0.2` (arm64), Bytecode release `21` | `fabric.mod.json` requires `java >= 21` |
| JUnit | `5.11.4` | Logic packages run without Minecraft |
| Ollama | `0.40.21` | Listening on `http://localhost:11434` |
| Ollama Model | `qwen2.5:7b` | 7.6B Q4_K_M instruct model |
| Cubiomes | `MC_1_21_1` | Built in Milestone 6/7 (`tools/cubiomes-cli`) |
