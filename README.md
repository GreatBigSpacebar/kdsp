# VSTBuilder & kdsp *(Incubating)*

**VSTBuilder** is a Kotlin Multiplatform workspace incubating **kdsp**—a Kotlin-to-native audio plugin framework that compiles stereo DSP graphs written in Kotlin into native **CLAP**, **VST3**, and **Standalone** binaries on 64-bit Windows without JUCE.

> **Status:** Both `kdsp` and `VSTBuilder` are **incubating** prototypes. APIs, generated C++ layout, and CLI commands may change.

## Architecture

- **`kdsp:core`** — Pure Kotlin DSL (`plugin { ... }`) and immutable DSP graph (`Input`, `Param`, `Const`, `Add`, `Multiply`, `Gain`, `Mix`, `Clip`, `Lowpass`, `Delay`, optional `ui { }`) with validation and deterministic FNV-1a parameter IDs.
- **`kdsp:codegen`** — Translates validated `PluginGraph`s into self-contained C++17 (`plugin.cpp`) and `CMakeLists.txt` (with `CLAP_EXT_PARAMS`, `CLAP_EXT_STATE`, `CLAP_EXT_AUDIO_PORTS`, `CLAP_EXT_TAIL`, and Win32 `CLAP_EXT_GUI`).
- **`build-logic/kdsp-gradle`** — Gradle plugin (`dev.kdsp.plugin`) providing `kdspExport`, `kdspBuild` (CMake + MSVC x64), and `kdspPackage` (Inno Setup `.exe` installer wizard).
- **`kdsp:cli`** — Project manager (`kdsp doctor`, `kdsp init`, `kdsp create`, `kdsp build`, `kdsp package`, `kdsp run`, `kdsp validate`).
- **`examples/gain` & `examples/echo`** — Reference plugins demonstrating stereo gain and filtered echo with a custom Win32 knob UI.
- **`desktopApp` & `shared`** — Original Kotlin Multiplatform / Compose Desktop template (see [KMP.md](KMP.md)), reserved for a future visual node editor.

## Quick Start (Windows x64)

1. Check or install the native toolchain (`JDK`, `CMake`, `MSVC C++ Build Tools`, `Inno Setup 6`):
   ```powershell
   .\gradlew.bat :kdsp:cli:run --args="doctor"
   ```
2. Build and package the **Echo** example (CLAP, VST3, Standalone `.exe`, and Windows installer):
   ```powershell
   .\gradlew.bat :examples:echo:kdspPackage
   ```
   Outputs are written to `examples/echo/build/kdsp/out/` and `examples/echo/build/kdsp/installer/`.
3. Run unit tests:
   ```powershell
   .\gradlew.bat :kdsp:core:jvmTest :kdsp:codegen:jvmTest
   ```

## Documentation

- Full tutorials, API reference, and examples are in the **Writerside** wiki ([Writerside/wiki.tree](Writerside/wiki.tree)).
- Original KMP/Compose template notes: [KMP.md](KMP.md).
