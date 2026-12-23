# Roadmap

**VSTBuilder & kdsp** is currently in the **incubating prototype** phase (`0.1.0-SNAPSHOT`).

## Completed (Milestones 0–7)

- [x] **M0**: Handwritten CLAP/VST3 gain plugin verified in FL Studio.
- [x] **M1**: KMP/JVM module layout (`kdsp/core`, `kdsp/codegen`, `kdsp/cli`, `build-logic/kdsp-gradle`, `examples/`).
- [x] **M2**: `kdsp/core` DSL, graph validation, and unit tests.
- [x] **M3**: `kdsp/codegen` C++17 & CMake generator + snapshot tests.
- [x] **M4**: `kdspExport`, `kdspBuild`, and `kdspPackage` Gradle tasks.
- [x] **M5**: `lowpass`, `delay`, `add`, `mix`, `clip`, `CLAP_EXT_TAIL`, and standalone `.exe` wrapper.
- [x] **M6**: `kdsp` CLI (`doctor`, `init`, `create`, `build`, `package`, `run`, `validate`) + Maven Local publishing.
- [x] **M7 (Stretch)**: `ui { }` DSL with Win32 `CLAP_EXT_GUI` rotary knobs (bridged to VST3).

## Planned (Post-Prototype)

- **Audio & Validator CI**: Run offline impulse/sine DSP tests, `clap-validator`, and `pluginval` in CI.
- **Versions Integration**: Read `kdsp/versions.properties` dynamically in `CppGenerator.generateCMakeLists()`.
- **Visual Node Editor (`desktopApp` / `shared`)**: Compose Multiplatform desktop UI wrapping `kdsp/core` and `kdsp/codegen`.
- **Expanded DSP & Targets**: Instruments/MIDI, presets, macOS/Linux builds, and installer code signing.
