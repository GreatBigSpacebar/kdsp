# Inside `kdsp`

This section documents the internal architecture, workspace layout, CLI responsibilities, third-party integrations, and governance model of **kdsp** *(target version `0.1.0-SNAPSHOT`)*.

---

## 1. `kdsp` Architecture

### High-Level System Overview

`kdsp` is a **compile-time DSP graph compiler** targeting 64-bit Windows audio plugins. Rather than embedding a JVM or a heavy C++ framework (like JUCE) inside the audio binary, `kdsp` splits plugin authoring from native compilation:

```mermaid
flowchart LR
    A["Kotlin Plugin (kdsp:core DSL)"] -->|kdspExport| B["build/kdsp/src/ (plugin.cpp + CMakeLists.txt)"]
    B -->|"kdspBuild (CMake + MSVC x64)"| C["build/kdsp/out/ (.clap, .vst3, .exe)"]
    C -->|"kdspPackage (Inno Setup)"| D["build/kdsp/installer/ (*-Setup.exe)"]
```

- **`kdsp:core`**: Pure Kotlin (`commonMain`) DSL (`plugin { ... }`) that constructs and validates an immutable `PluginGraph`.
- **`kdsp:codegen`**: Pure Kotlin (`commonMain`) code generator (`CppGenerator`) that emits self-contained C++17 (`plugin.cpp`) and `CMakeLists.txt`.
- **`build-logic/kdsp-gradle`**: Gradle plugin (`dev.kdsp.plugin`) orchestrating `kdspExport`, `kdspBuild`, and `kdspPackage`.
- **`kdsp:cli`**: Developer-facing CLI (`kdsp`) wrapping `gradlew.bat`, `winget`, and external validators.

### Execution & Lifecycle Model

1. **Graph Construction & Validation (`kdspExport`)**:
   - Gradle runs the user's `mainClass` via `JavaExec`.
   - `plugin(id, name) { ... }` builds `PluginGraph` and immediately calls `validate()`, throwing `GraphValidationException` on blank metadata, duplicate parameter keys, hash collisions, non-finite/inverted ranges, missing `output(...)`, or unknown parameter references.
2. **Code Emission (`CppGenerator`)**:
   - Scans `PluginGraph.output` to count `Lowpass` and `Delay` nodes and emits only the primitives actually used.
   - Writes `plugin.cpp` and `CMakeLists.txt` into `build/kdsp/src/`.
3. **Native Configure & Build (`kdspBuild`)**:
   - Invokes `cmake.exe` with `-G "Visual Studio 17 2022" -A x64 -DCLAP_WRAPPER_DOWNLOAD_DEPENDENCIES=TRUE` into `build/kdsp/cmake/`.
   - Compiles Release binaries with static MSVC runtime (`/MT`) and copies `.clap`, `.vst3`, and `.exe` into `build/kdsp/out/`.
4. **Audio Runtime Lifecycle (inside `plugin.cpp`)**:
   - `plugin_activate` → `prepare(sr)`: computes 5ms parameter smoothing coefficient and allocates `KdspDelay` ring buffers.
   - `plugin_process` → `process(proc)`: applies `CLAP_EVENT_PARAM_VALUE` at exact sample offsets (`hdr->time`), smooths parameters, flushes denormals (`< 1e-20f`), and writes stereo output. No heap allocations, locks, or I/O occur in `process`.
   - `plugin_reset` → `reset()`: snaps smoothed parameters and clears filter/delay state.
   - `plugin_destroy`: frees the plugin instance.
5. **Packaging (`kdspPackage`)**:
   - Generates `build/kdsp/package/<Name>.iss` and compiles it with `ISCC.exe` into `build/kdsp/installer/<Name>-<Version>-Setup.exe`.

```mermaid
sequenceDiagram
    participant Host as DAW Host
    participant GUI as Win32 GUI
    participant Audio as Audio Thread (process)

    Host->>Audio: plugin_activate -> prepare(sr)
    loop Every Audio Block
        Host->>Audio: CLAP_EVENT_PARAM_VALUE (offset)
        GUI-->>Audio: ui_dirty[p] = true (atomic)
        Audio->>Audio: smooth_params + DSP + denormal flush
        Audio-->>Host: out_events (if ui_dirty)
    end
    Host->>Audio: plugin_reset -> reset()
```

### Extension & Plugin Points

- **DSP Operations (`Signal` sealed interface)**: Adding a new DSP node requires adding a `Signal` subtype in `kdsp/core/Graph.kt`, a DSL helper in `kdsp/core/Dsl.kt`, validation rules in `PluginGraph.collectValidationErrors()`, and C++ emission in `CppGenerator.kt`.
- **CLAP Extensions**: `CppGenerator` emits `CLAP_EXT_PARAMS`, `CLAP_EXT_STATE`, `CLAP_EXT_AUDIO_PORTS`, `CLAP_EXT_TAIL` (when `Delay` is present), and `CLAP_EXT_GUI` (on `_WIN32` when `ui { }` is present).
- **Gradle Extension (`kdsp { ... }`)**: Exposes `pluginName`, `pluginId`, `pluginVersion`, `publisher`, `perUser`, and `mainClass`.

---

## 2. Governance & Sanitary Versioning Policy

`kdsp` enforces a strict **Sanitary Versioning Policy** (documented in [`CONTRIBUTING.md`](https://github.com/imayprojects/VSTBuilder/blob/main/CONTRIBUTING.md) and [`ROADMAP.md`](https://github.com/imayprojects/VSTBuilder/blob/main/ROADMAP.md)):

1. **Semantic Versioning (`MAJOR.MINOR.PATCH`)**:
   - `MAJOR`: Breaking API/ABI or architectural changes.
   - `MINOR`: Backward-compatible new features, DSP primitives, or targets.
   - `PATCH`: Bug fixes, optimizations, or documentation polish.
2. **`ROADMAP.md` Requirements**: Every target version must be **specified** (version + boundary), **described** (deliverables), **argued** (dependencies), and organized into **chronologically ordered sprints**.
3. **Version-Bump-First Rule**: The first edit of a new cycle must bump all version configuration files (`build.gradle.kts`, `KdspCore.kt`, `KdspCodegen.kt`, CLI templates, Writerside configs) to the next target version.

---

## 3. Project Structure & Tasks

### Repository & Workspace Layout

```text
VSTbuilder/
├── CONTRIBUTING.md           # Sanitary Versioning & Governance Policy
├── ROADMAP.md                # Chronological sprints and milestone roadmap
├── build-logic/
│   └── kdsp-gradle/          # Included Gradle plugin build (dev.kdsp.plugin v0.1.0-SNAPSHOT)
├── kdsp/
│   ├── versions.properties   # Pinned native dependency versions (clap, clap-wrapper, vst3sdk)
│   ├── core/                 # KMP (JVM) DSL, Signal graph, validation, unit tests (0.1.0-SNAPSHOT)
│   ├── codegen/              # KMP (JVM) C++17 & CMake generator (0.1.0-SNAPSHOT)
│   ├── runtime/              # C++ runtime headers (kdsp_runtime.hpp)
│   └── cli/                  # Standalone kdsp CLI + packageCli installer task (0.1.0-SNAPSHOT)
├── examples/
│   ├── gain/                 # Minimal stereo gain plugin (v0.1.0)
│   └── echo/                 # Filtered echo + Win32 knob UI (v0.1.0)
├── desktopApp/ & shared/     # Original KMP Compose Desktop template (reserved for visual node editor)
├── Writerside/               # Project documentation wiki (instance version 0.1.0)
└── .github/workflows/        # CI/docs workflows (build-wiki.yml)
```

### Core Project Tasks

| Task | Inputs | Outputs | Side Effects |
| --- | --- | --- | --- |
| `:kdsp:core:jvmTest` | `kdsp/core/src/commonTest` | Test report | None |
| `:kdsp:codegen:jvmTest` | `kdsp/codegen/src/commonTest` | Test report | None |
| `kdspExport` | `mainClass` Kotlin sources | `build/kdsp/src/{plugin.cpp, CMakeLists.txt}` | Runs `JavaExec` |
| `kdspBuild` | `build/kdsp/src/` | `build/kdsp/out/*.{clap,vst3,exe}` | Clones/builds C++ deps in `build/kdsp/cmake/` |
| `kdspPackage` | `build/kdsp/out/` | `build/kdsp/package/*.iss`, `build/kdsp/installer/*-Setup.exe` | Invokes `ISCC.exe` |
| `:kdsp:cli:packageCli` | `kdsp/cli` + Gradle wrapper | `kdsp/cli/build/installer/kdsp-0.1.0-Setup.exe` | Invokes `ISCC.exe` |
| `publishToMavenLocal` | `kdsp:core`, `kdsp:codegen`, `kdsp-gradle` | `~/.m2/repository/dev/kdsp/...` | Enables external `kdsp create` projects |

---

## 4. Third-Party Technologies & Integration

### Integration Matrix

| Technology | Role | Boundary | Version / Constraint | Docs |
| --- | --- | --- | --- | --- |
| **CLAP** | Core audio plugin ABI | Build-time (`FetchContent`) + C++ runtime | `1.2.11` | [cleveraudio.org](https://cleveraudio.org/) |
| **clap-wrapper** | Bridges CLAP to VST3 & Standalone | Build-time (`FetchContent`) | `v0.18.0` | [free-audio/clap-wrapper](https://github.com/free-audio/clap-wrapper) |
| **VST3 SDK** | Steinberg VST3 interfaces | Build-time (`CPM` via `clap-wrapper`) | `v3.8.0_build_66` | [steinbergmedia/vst3sdk](https://github.com/steinbergmedia/vst3sdk) |
| **WIL** | Windows Implementation Library | Build-time (`CPM` via `clap-wrapper`) | `1.0.240803.1` | [microsoft/wil](https://github.com/microsoft/wil) |
| **CMake + MSVC** | x64 native build & static CRT | Build-time (`kdspBuild`) | CMake `3.21+`, VS 2022 `x64` | [cmake.org](https://cmake.org/) |
| **Inno Setup 6** | Windows `.exe` installer wizard | Packaging (`kdspPackage`, `packageCli`) | Inno Setup 6 (`ISCC.exe`) | [jrsoftware.org](https://jrsoftware.org/isinfo.php) |

---

## Glossary / Key Terms

- **CLAP**: *Clever Audio Plugin* — modern open-source audio plugin standard used as `kdsp`'s primary native target.
- **clap-wrapper**: Wrapper library that turns a CLAP plugin into a VST3 plugin and a standalone Windows executable.
- **FNV-1a**: Fast, deterministic 32-bit non-cryptographic hash used to map string parameter keys to stable `clap_id` values.
- **Sanitary Versioning**: A disciplined workflow enforcing SemVer, structured roadmaps, and version-bump-first edits.
