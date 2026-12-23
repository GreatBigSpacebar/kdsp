# Roadmap

This document summarizes the active and planned version targets for **VSTBuilder & kdsp** in alignment with our **Sanitary Versioning Policy** (see [`CONTRIBUTING.md`](https://github.com/imayprojects/VSTBuilder/blob/main/CONTRIBUTING.md) and [`ROADMAP.md`](https://github.com/imayprojects/VSTBuilder/blob/main/ROADMAP.md)).

## Active Target Version: `0.1.0-SNAPSHOT` — Phase 0: Compiler Trustworthiness & Safety Net

- **Sprint 0.1.1**: Shared-Node Double-Evaluation Fix & Local Variable Emission (`f + f` bug fix).
- **Sprint 0.1.2**: Versioned Binary State Format (`KDSP` magic + `(id, value)` pairs) & Parameter Identity Integrity.
- **Sprint 0.1.3**: Thread Safety (SPSC ring buffer & atomic base values) & Win32 GUI Window Class Isolation.
- **Sprint 0.1.4**: Dynamic Version Properties (`versions.properties` in CMake output) & String Escaping Verification.

## Planned Future Versions

- **`0.2.0-SNAPSHOT`**: MVP Graph Document, KernelIR & Sidechain Engine (Parallel-filter ducker, `GraphDocument` JSON, `KernelIR`, `sidechainIn`, `manifest.lock.json`).
- **`0.3.0-SNAPSHOT`**: Ktor-Inspired Modular DSL & Custom Component SPI (`install(...)` features, `module { }` scopes, `CustomNode` SPI, SVF filter).
- **`0.4.0-SNAPSHOT`**: VSTBuilder Desktop Editor & Round-Trip Tooling (Compose Multiplatform node canvas, inspector, Export View, `kdspDescribe`).
- **`0.5.0-SNAPSHOT`**: Advanced DSP, Polyphonic MIDI & Multi-Platform (Instruments, macros, formulas, macOS/Linux).
- **`1.0.0`**: Production Stable Release & Code Signing.
