# Changelog

All notable changes to **VSTBuilder & kdsp** *(incubating)* are documented here.

## `0.2.0-SNAPSHOT` (2026-12-25)

### Changed
- Bumped `kdsp` (`core`, `codegen`, `kdsp-gradle`, `cli`) to `0.2.0-SNAPSHOT` and CLI installer to `kdsp-0.2.0-Setup.exe`.
- Added `.agent-artifacts/kdsp-spi-spec-and-plan.md` and `.agent-artifacts/layered-dsp-authoring-spec.md` defining the three-tier authoring model (`SignalScope` → `DspComponent`/`ModuleBuilder` → `PluginBuilder`), zero-C++ `DspComponent` SPI, and `@UnsafeRawCpp` escape hatch.

## `0.1.0-SNAPSHOT` (2026-12-23)

### Added
- **Sanitary Versioning Policy**: Introduced repo-wide policy ([`CONTRIBUTING.md`](https://github.com/imayprojects/VSTBuilder/blob/main/CONTRIBUTING.md)) enforcing strict Semantic Versioning (`MAJOR.MINOR.PATCH`), structured roadmap deliverables in [`ROADMAP.md`](https://github.com/imayprojects/VSTBuilder/blob/main/ROADMAP.md), and a mandatory **Version-Bump-First** development workflow.
- **Core DSL (`kdsp:core`)**: Immutable `Signal` graph (`Input`, `Param`, `Const`, `Add`, `Multiply`, `Gain`, `Mix`, `Clip`, `Lowpass`, `Delay`), deterministic FNV-1a parameter IDs, `Milliseconds` (`Int.ms` / `Float.ms`), `ui { knob(...) }` block, and `PluginGraph.validate()`.
- **C++17 Codegen (`kdsp:codegen`)**: `CppGenerator` emitting self-contained `plugin.cpp` (with `CLAP_EXT_PARAMS`, `CLAP_EXT_STATE`, `CLAP_EXT_AUDIO_PORTS`, `CLAP_EXT_TAIL`, and Win32 `CLAP_EXT_GUI` rotary knobs) and `CMakeLists.txt` (CLAP `1.2.11`, `clap-wrapper v0.18.0`, VST3 SDK `v3.8.0_build_66`, Standalone wrapper).
- **Gradle Plugin (`dev.kdsp.plugin`)**: `kdspExport`, `kdspBuild` (CMake + MSVC x64 static CRT), and `kdspPackage` (Inno Setup `.exe` installer wizard).
- **CLI (`kdsp`)**: `doctor`, `init`, `create` (with bundled Gradle wrapper, `.gitignore`, `git init`, and initial `kdspExport`), `build`, `package`, `run`, `validate`, and `:kdsp:cli:packageCli`.
- **Examples**: `examples/gain` and `examples/echo` (with Win32 custom knob UI).
- **Documentation**: Writerside wiki (`Welcome`, `Inside kdsp`, `DSL Guide`, `DSL Reference`, `Tutorials`, `API Reference`, `Examples`, `Changelog`, `Roadmap`).
