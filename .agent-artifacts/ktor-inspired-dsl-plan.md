# Staged Plan: Ktor-Inspired `kdsp` DSL & Extensible Components

## Goal

Evolve the `kdsp` DSL from a single flat `plugin { ... }` block into a **Ktor-inspired, modular DSL** where:
1. Plugins and reusable DSP modules are configured with `install(...)` feature blocks (e.g., `install(StatePersistence)`, `install(TailReporting)`, `install(Win32Ui) { ... }`).
2. Signal routing and processing live in structured `dsp { ... }` / `module { ... }` scopes.
3. Developers can **define and register custom DSP components** (e.g., custom filters like SVF, saturators, or arbitrary C++ algorithms) and extend the DSL syntax without modifying `kdsp:core` or `kdsp:codegen`.

---

## Target Syntax Preview

```kotlin
fun main(args: Array<String>) = kdspPlugin(
    id = "com.example.echo",
    name = "Echo",
) {
    install(AudioPorts.Stereo)
    install(StatePersistence)
    install(Win32Ui) {
        size(320, 190)
        knob("tone", label = "Tone")
        knob("feedback", label = "Feedback")
    }

    val tone = param("tone", 200f..12_000f, default = 4_000f)
    val feedback = param("feedback", 0f..0.9f, default = 0.35f)

    dsp {
        output(
            input
                .svfLowpass(cutoff = tone, resonance = 0.7f)
                .delay(time = 350.ms, feedback = feedback)
        )
    }
}.export(args)
```

---

## Staged Implementation Plan

### Stage 1: Feature / `install(...)` Architecture (`kdsp:core`)
- Introduce `KdspFeature<TConfig, TFeature>` (mirroring Ktor's `Plugin<Application, TConfig, TFeature>`):
  - `install(feature) { ... }` on `PluginBuilder` to configure prerequisite capabilities (`AudioPorts`, `StatePersistence`, `TailReporting`, `Win32Ui`, `ParameterSmoothing`).
  - Default features auto-installed unless overridden, keeping minimal plugins concise.
- **Done when:** Existing `gain` and `echo` examples compile and pass `GraphTest` using `install(...)` + `dsp { ... }`.

### Stage 2: Composable `module { ... }` Scopes (`kdsp:core`)
- Add `fun PluginBuilder.module(block: ModuleBuilder.() -> Unit)` so large plugins can split parameter declarations and DSP subgraphs into reusable Kotlin functions (mirroring Ktor's `Application.module()`).
- Support `Signal` extension helpers that encapsulate multi-node subgraphs.
- **Done when:** A multi-module plugin (e.g., `input` → `eqModule()` → `echoModule()`) validates and exports cleanly.

### Stage 3: Custom Component SPI (`kdsp:core` + `kdsp:codegen`)
- Replace closed `when (signal)` switching in `CppGenerator` with a **Component Registry / SPI**:
  - `CustomNode(id, inputs, params, stateStructCpp, prepareCpp, resetCpp, processCpp)` in `kdsp:core`.
  - Developers define a `DspComponent` (specifying its C++ state struct, `prepare`, `reset`, and per-sample `process` body) and expose a Kotlin `Signal.myAlgo(...)` extension function.
  - `CppGenerator` collects all registered `CustomNode` definitions, emits their structs once, and wires their `prepare`/`reset`/`process` calls automatically.
- **Done when:** A developer-defined **SVF (State Variable Filter)** component—written entirely outside `kdsp:core` and `kdsp:codegen`—compiles to `plugin.cpp` and builds in `kdspBuild`.

### Stage 4: Built-in Component Library & Docs
- Port `Lowpass`, `Delay`, and a new `Svf` (State Variable Filter) to the `DspComponent` SPI as reference implementations.
- Update `dsl-reference.md`, `dsl-guide.md`, and `inside-kdsp.md` with custom component authoring recipes.
- **Done when:** `CppGeneratorTest` and `:examples:echo:kdspPackage` pass with the new architecture.
