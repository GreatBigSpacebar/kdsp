# Welcome to KDsp

**KDsp** is a Kotlin-to-native audio plugin framework. You define stereo audio effects in pure Kotlin, and KDsp validates the DSP graph, generates C++17 code, and compiles native **CLAP**, **VST3**, and **Standalone** binaries on 64-bit Windows—without JUCE.

> **Current Version:** `0.2.0-SNAPSHOT` (Active Target Version)

## What KDsp Includes

- **`kdsp:core`** — Pure Kotlin DSL (`plugin { ... }`) and immutable DSP graph with compile-time/runtime validation and FNV-1a deterministic parameter hashing.
- **`kdsp:codegen`** — Translates a validated `PluginGraph` into self-contained C++17 (`plugin.cpp`) and `CMakeLists.txt`.
- **`kdsp-gradle`** — Gradle plugin (`dev.kdsp.plugin`) providing `kdspExport`, `kdspBuild`, and `kdspPackage`.
- **`kdsp` CLI** — Project manager (`doctor`, `init`, `create`, `build`, `package`, `run`, `validate`).

## How a Build Works

1. Your Kotlin `main` function builds and validates a `PluginGraph`.
2. `kdspExport` runs it on the JVM and emits `plugin.cpp` and `CMakeLists.txt` into `build/kdsp/src/`.
3. `kdspBuild` configures CMake and compiles Release binaries with MSVC x64 against **CLAP** (`1.2.11`), **clap-wrapper** (`v0.18.0`), and **VST3 SDK** (`v3.8.0_build_66`), collecting `.clap`, `.vst3`, and `.exe` into `build/kdsp/out/`.
4. `kdspPackage` generates an Inno Setup script and compiles a Windows installer wizard (`.exe`) into `build/kdsp/installer/`.

## Governance & Contributions

KDsp operates under a **Sanitary Versioning Policy** (see `CONTRIBUTING.md` and `ROADMAP.md`), maintaining strict alignment between `MAJOR.MINOR.PATCH` versioning, sprint-based roadmap deliverables, and a Version-Bump-First development cycle.
