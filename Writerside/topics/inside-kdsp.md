# Inside `kdsp`

This section documents the internal architecture, workspace layout, CLI responsibilities, and third-party integrations of **kdsp** *(incubating)*.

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
- **`kdsp:cli`**: Thin developer-facing CLI (`kdsp`) wrapping `gradlew.bat`, `winget`, and external validators.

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

### State, Caching & Concurrency

- **Gradle Configuration Cache**: `KdspGradlePlugin`, `KdspBuildTask`, and `KdspPackageTask` are configuration-cache compatible.
- **Incremental CMake Builds**: `KdspBuildTask.cmakeBuildDir` is marked `@Internal` so Gradle does not delete `build/kdsp/cmake/` between runs, preserving downloaded `FetchContent` / `CPM` dependencies (`clap`, `clap-wrapper`, `vst3sdk`, `wil`).
- **Real-Time Audio Thread Safety**: Parameter updates from the Win32 GUI (`ui_dirty[p]`) use `std::atomic<bool>` so the UI thread never blocks the audio thread.

### Design Trade-Offs & Invariants

> [!WARNING]
> **Breaking these invariants will break saved DAW projects:**
> - **Parameter IDs** are derived deterministically from the string key via FNV-1a 32-bit hash (`parameterIdFromKey(key)`), **never** from declaration order.
> - **Plugin IDs** (`id = "com.example..."`) must never change after release.

- **Non-goals (current prototype):** Instruments/MIDI, macOS/Linux targets, code signing, and a Compose visual node editor.
- **Process I/O inside Gradle Daemon:** `KdspBuildTask` closes child stdin and streams stdout/stderr via `logger.lifecycle(...)` instead of `ProcessBuilder.inheritIO()`, which hangs inside a headless Gradle daemon on Windows.

---

## 2. Project Structure & Tasks

### Repository & Workspace Layout

```text
VSTbuilder/
├── build-logic/
│   └── kdsp-gradle/          # Included Gradle plugin build (dev.kdsp.plugin)
├── kdsp/
│   ├── versions.properties   # Pinned native versions (clap, clap-wrapper, vst3sdk)
│   ├── core/                 # KMP (JVM) DSL, Signal graph, validation, unit tests
│   ├── codegen/              # KMP (JVM) C++17 & CMake generator, snapshot tests
│   ├── runtime/              # Placeholder C++ header (kdsp_runtime.hpp)
│   └── cli/                  # Standalone kdsp CLI + packageCli installer task
├── examples/
│   ├── gain/                 # Minimal stereo gain plugin
│   └── echo/                 # Filtered echo + Win32 knob UI
├── desktopApp/ & shared/     # Original KMP Compose Desktop template (untouched)
├── Writerside/               # Project documentation wiki (id: wiki, name: KDsp)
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

### Multi-Module & Dependency Rules

```mermaid
flowchart TD
    Core["kdsp:core (commonMain)"]
    Codegen["kdsp:codegen (commonMain)"] --> Core
    Examples["examples/gain & examples/echo"] --> Core
    Examples --> Codegen
    Examples -.->|applies| GradlePlugin["dev.kdsp.plugin (kdsp-gradle)"]
    Cli["kdsp:cli"] -.->|invokes| GradlePlugin
```

- `kdsp:core` and `kdsp:codegen` must **never** depend on Compose, `desktopApp`, or `shared`.
- `kdsp:codegen` depends on `kdsp:core`.
- Example projects (`examples/gain`, `examples/echo`) apply `id("dev.kdsp.plugin")` via `includeBuild("build-logic/kdsp-gradle")` in `settings.gradle.kts`.
- External projects created by `kdsp create` resolve `dev.kdsp:*` from `mavenLocal()`.

---

## 3. Role & Functions of the `kdsp` CLI

### Responsibilities

The `kdsp` CLI (`kdsp/cli`) is a **thin orchestration layer** over `gradlew.bat`, `winget`, and native validators. It does not implement DSP or C++ compilation itself—ensuring IDE, CLI, and CI builds behave identically.

### Command Taxonomy

| Category | Command | Purpose | Exit Codes |
| --- | --- | --- | --- |
| **Diagnostics** | `kdsp doctor` | Checks JDK, CMake, MSVC C++, Inno Setup, `clap-validator`, `pluginval` | `0` |
| **Setup** | `kdsp init` | Installs missing `CMake`, `MSVC C++`, `Inno Setup` via `winget` | `0` / `winget` code |
| **Scaffolding** | `kdsp create <name>` | Creates project, extracts Gradle wrapper, runs `git init` & `kdspExport` | `0` / `1` |
| **Build** | `kdsp build` | Runs `gradlew.bat kdspBuild` | Gradle exit code |
| **Package** | `kdsp package` | Runs `gradlew.bat kdspPackage` | Gradle exit code |
| **Execution** | `kdsp run` | Runs `kdspBuild` and launches `build/kdsp/out/*.exe` | `0` / `1` |
| **Validation** | `kdsp validate` | Runs `clap-validator` & `pluginval` if on `PATH` | `0` / validator code |

### Configuration & Environment Precedence

1. **Gradle DSL (`kdsp { ... }` in `build.gradle.kts`)**: Overrides plugin name, ID, version, publisher, `perUser`, and `mainClass`.
2. **Environment & `PATH`**: Tool discovery checks standard Windows install paths (`C:\Program Files\CMake\bin\cmake.exe`, `%LOCALAPPDATA%\Programs\Inno Setup 6\ISCC.exe`, `vswhere.exe`) and falls back to `PATH`.
3. **Defaults**: `perUser = false` (system-wide install with UAC dialog override), `pluginVersion = "0.1.0"`.

### Observability & Developer Ergonomics

- `kdsp create` warns immediately if `CMake`, `MSVC C++ Build Tools`, or `Inno Setup` are missing and suggests `kdsp init`.
- `kdspBuild` streams CMake and MSBuild output directly to the console via Gradle lifecycle logging.
- **Offline behavior**: Once `dev.kdsp` is in `~/.m2/repository` and CMake has populated `build/kdsp/cmake/_deps/`, subsequent builds work offline. `[TODO: verify]` full offline CMake configure with `-DFETCHCONTENT_FULLY_DISCONNECTED=ON`.

---

## 4. Third-Party Technologies & Integration

### Integration Matrix

| Technology | Role | Boundary | Version / Constraint | Docs |
| --- | --- | --- | --- | --- |
| **CLAP** | Core audio plugin ABI | Build-time (`FetchContent`) + C++ runtime | `1.2.11` | [cleveraudio.org](https://cleveraudio.org/) |
| **clap-wrapper** | Bridges CLAP to VST3 & Standalone | Build-time (`FetchContent`) | `v0.18.0` (requires CLAP `1.2.11`) | [free-audio/clap-wrapper](https://github.com/free-audio/clap-wrapper) |
| **VST3 SDK** | Steinberg VST3 interfaces | Build-time (`CPM` via `clap-wrapper`) | `v3.8.0_build_66` | [steinbergmedia/vst3sdk](https://github.com/steinbergmedia/vst3sdk) |
| **WIL** | Windows Implementation Library | Build-time (`CPM` via `clap-wrapper`) | `1.0.240803.1` | [microsoft/wil](https://github.com/microsoft/wil) |
| **CMake + MSVC** | x64 native build & static CRT | Build-time (`kdspBuild`) | CMake `3.21+`, VS 2022 `x64` | [cmake.org](https://cmake.org/) |
| **Inno Setup 6** | Windows `.exe` installer wizard | Packaging (`kdspPackage`, `packageCli`) | Inno Setup 6 (`ISCC.exe`) | [jrsoftware.org](https://jrsoftware.org/isinfo.php) |
| **Writerside** | Documentation site builder | CI (`.github/workflows/build-wiki.yml`) | `JetBrains/writerside-github-action@v4` | [jetbrains.com/writerside](https://www.jetbrains.com/writerside/) |

### Data & Control Handoffs

- **VST3 Symbol Export**: `clap-wrapper` requires `clap_entry` to be exported by the VST3 module. `CppGenerator` compiles `plugin.cpp` directly into `${target}_vst3` (rather than linking a static library) so `clap_entry` is never stripped.
- **Standalone Wrapper**: `clap-wrapper` expects `HOSTED_CLAP_NAME` to be defined when compiling `wrapasstandalone_windows.cpp`; `CppGenerator` passes it via `target_compile_definitions`.
- **Win32 GUI**: `CppGenerator` defines `NOMINMAX` before `<windows.h>` so `std::min`/`std::max`/`std::clamp` are not broken by Windows macros.

### Upgrade, Fallback & Lock-In Risks

- **Pinned Versions**: Native dependency tags are tracked in `kdsp/versions.properties`. `[TODO: verify]` `CppGenerator.generateCMakeLists()` currently uses default parameters (`1.2.11`, `v0.18.0`) rather than reading `versions.properties` at runtime.
- **Validator Availability**: `kdsp validate` skips `clap-validator` / `pluginval` gracefully if they are not on `PATH`.

---

## Glossary / Key Terms

- **CLAP**: *Clever Audio Plugin* — modern open-source audio plugin standard used as `kdsp`'s primary native target.
- **clap-wrapper**: Wrapper library that turns a CLAP plugin into a VST3 plugin and a standalone Windows executable.
- **FNV-1a**: Fast, deterministic 32-bit non-cryptographic hash used to map string parameter keys to stable `clap_id` values.
- **Maven Local**: Local Gradle/Maven cache (`~/.m2/repository`) used to share `dev.kdsp` artifacts with external `kdsp create` projects.

---

## Contributor Checklist

When modifying `kdsp` internals:

1. **Core DSL / Graph changes (`kdsp/core`)**: Update `GraphTest.kt` and `Writerside/topics/api-core-dsl.md`.
2. **Codegen changes (`kdsp/codegen`)**: Update `CppGeneratorTest.kt`, `Writerside/topics/api-codegen.md`, and re-run `.\gradlew.bat :examples:echo:kdspPackage`.
3. **Gradle plugin or CLI changes (`kdsp-gradle`, `kdsp/cli`)**: Re-run `publishToMavenLocal` and `:kdsp:cli:packageCli`, test `kdsp create` in a temp directory, and update `Writerside/topics/api-cli-gradle.md`.
