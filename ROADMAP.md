# VSTBuilder & kdsp Roadmap

This document defines the chronologically ordered version targets, milestone deliverables, dependency constraints, and architectural trade-offs for `kdsp` and `VSTBuilder` in accordance with the project's **Sanitary Versioning Policy** ([`CONTRIBUTING.md`](CONTRIBUTING.md)).

---

## Active Target Version: `0.1.0-SNAPSHOT` — Phase 0: Compiler Trustworthiness & Safety Net

### Scope Boundary
- **IN SCOPE:** Shared-node double-evaluation fix (emitting nodes once into named local variables), versioned binary state format (`KDSP` magic + `(id, value)` pairs), thread-safe parameter snapshotting, unique Win32 `WNDCLASS` registration per DLL, string escaping, dynamic `versions.properties` C++ codegen parsing, offline audio unit tests.
- **OUT OF SCOPE:** `GraphDocument` JSON schema (deferred to `0.2.0`), sidechain audio ports (deferred to `0.2.0`), Ktor-style DSL `install(...)` (deferred to `0.3.0`), VSTBuilder desktop editor (deferred to `0.4.0`).

---

### Sprints & Deliverables

#### Sprint 0.1.1: Shared-Node Double-Evaluation Fix & Local Variable Emission
- **Deliverables:**
  - Refactor `CppGenerator` to emit shared signal nodes (`lowpass`, `delay`, `gain`) once into dependency-ordered local variables instead of recursively inlining expressions.
  - Fix double-evaluation audio corruption on expressions like `f + f` and exponential source code growth.
- **Argument & Dependencies:**
  - *Why First:* Eliminates critical audio rendering bug (Blocker #1 in architecture review) before introducing new graph models.

#### Sprint 0.1.2: Versioned Binary State Format & Parameter Identity Integrity
- **Deliverables:**
  - Replace raw float array state format in `CLAP_EXT_STATE` with structured binary format: `char[4] magic = 'KDSP'`, `u16 format = 1`, `u32 count`, followed by `(u32 paramId, f64 value)` pairs.
  - Validate state streams on load into temporary snapshots before applying; ignore unknown parameter IDs and apply defaults for missing IDs.
- **Argument & Dependencies:**
  - *Why Next:* Fixes critical state corruption bug (Blocker #2 in architecture review) where reordering parameter declarations swapped saved values.

#### Sprint 0.1.3: Thread Safety & Win32 GUI Window Class Isolation
- **Deliverables:**
  - Change base parameter storage in C++ to `std::atomic<float>` and introduce a single-producer single-consumer (SPSC) ring buffer for GUI edit events (`GESTURE_BEGIN`, `PARAM_VALUE`, `GESTURE_END`).
  - Isolate Win32 `WNDCLASS` registration in `gui_create` using a unique class name incorporating the plugin ID hash registered against the plugin DLL's `HINSTANCE`.
- **Argument & Dependencies:**
  - *Why Next:* Fixes audio thread race conditions (Blocker #3) and prevents Win32 window procedure collisions when multiple `kdsp` plugins are loaded in a host.

#### Sprint 0.1.4: Dynamic Version Properties & String Escaping Verification
- **Deliverables:**
  - Parse `kdsp/versions.properties` dynamically in `CppGenerator` to emit pinned CLAP, `clap-wrapper`, and VST3 SDK version tags in `CMakeLists.txt`.
  - Add escaping for plugin names, IDs, parameter keys, and labels containing quotes or special characters before emission to C++, CMake, or Inno Setup.
- **Argument & Dependencies:**
  - *Why Last in 0.1.0:* Finalizes compiler reliability and build sanity before moving to the document model in `0.2.0`.

---

## Planned Future Versions

### `0.2.0-SNAPSHOT` — MVP Graph Document, KernelIR & Sidechain Engine (Phase 1 & 2)

- **Specified:** Version `0.2.0-SNAPSHOT` (Minor Target).
- **Scope Boundary:**
  - **IN SCOPE:** Canonical `GraphDocument` JSON schema, component descriptors (`Component` SPI), compiler passes (Validate, Flatten, Normalize, Prune, Manifest, Schedule, Lower), single-assignment `KernelIR`, sidechain audio ports (`sidechainIn`), envelope follower node (`EnvPeak`), ducker reference plugin, `manifest.lock.json` compatibility locking.
  - **OUT OF SCOPE:** Ktor-style DSL `install(...)` (deferred to `0.3.0`), VSTBuilder Compose desktop app (deferred to `0.4.0`).
- **Sprints:**
  - **Sprint 0.2.1: `GraphDocument` JSON Schema & Component Descriptors**
    - Implement `GraphDocument`, `PortSpec`, `PortRef`, `Connection`, `Node` with `kotlinx.serialization`. Create `Component` descriptor interface encapsulating ports, params, and C++ code definitions per primitive.
  - **Sprint 0.2.2: Compiler Pipeline & KernelIR Emission**
    - Implement pure compiler passes (Validate, Flatten, Normalize, Prune, Manifest, Schedule) using Kahn's topological sort and `KernelIR` lowering. Emit single-assignment C++ kernels.
  - **Sprint 0.2.3: Sidechain Audio Bus & Envelope Ducker Module**
    - Add `sidechainIn` port, `envelope` detector node (`EnvPeak`), `vca` node, and Key Source selector ("Internal / External"). Prune unused sidechain buses automatically.
  - **Sprint 0.2.4: Host Manifest Locking & Compatibility Shield**
    - Emit `manifest.lock.json` and fail builds if parameters or audio buses are removed or modified without `--accept-breaking`.
- **Argument:**
  - Establishes the canonical intermediate representation (IR) and completes the parallel-filter ducker with sidechain MVP proof-of-concept.

---

### `0.3.0-SNAPSHOT` — Ktor-Inspired Modular DSL & Custom Component SPI

- **Specified:** Version `0.3.0-SNAPSHOT` (Minor Target).
- **Scope Boundary:**
  - **IN SCOPE:** Feature `install(...)` framework (`AudioPorts`, `StatePersistence`, `Win32Ui`, `TailReporting`), `dsp { ... }` and `module { ... }` scopes, `CustomNode` / `DspComponent` SPI for third-party component extensions (e.g. State Variable Filter - SVF).
  - **OUT OF SCOPE:** VSTBuilder Compose Desktop UI (deferred to `0.4.0`).
- **Sprints:**
  - **Sprint 0.3.1: Feature `install(...)` Framework**
    - Implement `KdspFeature<TConfig, TFeature>` in `kdsp:core` allowing modular feature installation (`install(Win32Ui) { ... }`).
  - **Sprint 0.3.2: Reusable `module { ... }` Scopes & `@DslMarker` Safeguards**
    - Implement `module("name") { ... }` scopes with namespaced parameter keys and `@DslMarker` receiver protection.
  - **Sprint 0.3.3: Third-Party Custom Component SPI & SVF Implementation**
    - Expose `CustomNode` registration SPI allowing external libraries to supply C++ structs and per-sample tick bodies. Port SVF (trapezoidal zero-delay feedback filter) to the SPI.
- **Argument:**
  - Extends framework capabilities beyond built-in primitives without modifying `kdsp:core` or `kdsp:codegen`.

---

### `0.4.0-SNAPSHOT` — VSTBuilder Desktop Editor & Round-Trip Tooling (Phase 3)

- **Specified:** Version `0.4.0-SNAPSHOT` (Minor Target).
- **Scope Boundary:**
  - **IN SCOPE:** `desktopApp` & `shared` Compose Multiplatform visual node editor, node canvas (add, delete, connect), inspector, diagnostic list, Export View, `kdspDescribe` task, Kotlin code generator (`GraphDocument` ➔ `Patch.kt`).
- **Sprints:**
  - **Sprint 0.4.1: `kdspDescribe` Task & Kotlin Code Generator**
    - Implement `kdspDescribe` Gradle task executing plugin DSL and outputting `GraphDocument` JSON. Add KotlinPoet emitter for `Patch.kt` generation.
  - **Sprint 0.4.2: VSTBuilder Compose Desktop Node Canvas & Inspector**
    - Build visual node canvas, wiring system, parameter inspector, and diagnostic error viewer in `shared` / `desktopApp`.
  - **Sprint 0.4.3: Export View & Integrated Diagnostic Error Boundary**
    - Implement Export View tab managing target formats, output directories, toolchain status, and live compiler log output.
- **Argument:**
  - Provides a complete Compose Desktop application workspace for visual plugin authoring.

---

### `0.5.0-SNAPSHOT` — Advanced DSP, Polyphonic MIDI & Multi-Platform

- **Specified:** Version `0.5.0-SNAPSHOT` (Minor Target).
- **Described:** Polyphonic MIDI (`CLAP_EXT_NOTE_PORTS`), synthesizer instrument graphs, macro modulation with curves/polarity, formula control nodes, Linkwitz-Riley crossovers, macOS (AU/CLAP) & Linux CMake targets.

---

### `1.0.0` — Production Stable Release & Code Signing

- **Specified:** Version `1.0.0` (Major Target).
- **Described:** Frozen Kotlin DSL API and C++ ABI guarantees, automated Windows `signtool` code-signing in `kdspPackage`, comprehensive documentation, and production release distribution.
