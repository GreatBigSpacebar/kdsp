# `kdsp` Component & Feature SPI — Exhaustive Specification and Implementation Plan

## 1. Purpose & Design Goals

The `kdsp` **Service Provider Interface (SPI)** decouples the core compiler (`kdsp:core` and `kdsp:codegen`) from individual DSP algorithms and host features. It enables third-party developers and plugin authors to:

1. **Author custom DSP components** (e.g., State-Variable Filters, saturators, compressors, reverbs) in external libraries without modifying `kdsp:core` or `kdsp:codegen`.
2. **Extend the Kotlin DSL** with ergonomic `Signal` extension functions (e.g., `input.svfLowpass(cutoff, res)`).
3. **Install & configure host features** using Ktor-inspired `install(...)` blocks (`StatePersistence`, `TailReporting`, `Win32Ui`, `ParameterSmoothing`).
4. **Guarantee real-time safety** by separating `prepare` (allocation), `reset` (state clearing), and `process` (lock-free, allocation-free per-sample DSP).

---

## 2. Architecture & Component Flow

### System Architecture (`kdsp:core` ↔ `kdsp:codegen` ↔ Native C++)

```mermaid
flowchart TD
    subgraph UserCode ["Plugin / External Library"]
        DSL["Kotlin DSL (kdspPlugin / module)"]
        ExtFn["Signal.svfLowpass(...)"]
        Comp["SvfComponent : DspComponent"]
    end

    subgraph KdspCore ["kdsp:core"]
        Graph["PluginGraph (Immutable AST)"]
        CustomNode["Signal.CustomNode"]
        FeatureReg["KdspFeature Registry"]
        Validator["GraphValidator"]
    end

    subgraph KdspCodegen ["kdsp:codegen"]
        Scanner["GraphScanner (Deduplicate & Index)"]
        Emitter["CppGenerator"]
    end

    subgraph NativeOut ["build/kdsp/src/"]
        Cpp["plugin.cpp (C++17 + CLAP)"]
        CMake["CMakeLists.txt"]
    end

    DSL --> Graph
    ExtFn --> CustomNode
    CustomNode --> Comp
    CustomNode --> Graph
    DSL --> FeatureReg
    FeatureReg --> Graph
    Graph --> Validator
    Validator --> Scanner
    Scanner --> Emitter
    Emitter --> Cpp
    Emitter --> CMake
```

### Code Generation & Runtime Lifecycle

```mermaid
sequenceDiagram
    participant Dev as Plugin Author
    participant Core as kdsp:core
    participant Gen as CppGenerator
    participant CMake as CMake + MSVC
    participant DAW as DAW Host (CLAP/VST3)

    Dev->>Core: plugin { install(...); output(input.myAlgo(...)) }
    Core->>Core: validate() (cycles, types, ranges, IDs)
    Core-->>Gen: Validated PluginGraph
    Gen->>Gen: Scan CustomNodes & deduplicate C++ structs
    Gen->>Gen: Emit struct defs, member fields, prepare(), reset(), process()
    Gen-->>CMake: plugin.cpp + CMakeLists.txt
    CMake-->>DAW: <Name>.clap / <Name>.vst3 / <Name>.exe
    DAW->>DAW: plugin_activate -> prepare(sr)
    loop Every Audio Block
        DAW->>DAW: process() -> CustomNode::process(ch, inputs...)
    end
```

---

## 3. Core SPI Contracts (`kdsp:core`) — Revised (Zero-C++ Default)

### Resolving the `emitCppStruct` / `emitInitializer` Tension

Requiring everyday `DspComponent` authors to write raw C++ (`emitCppStruct()` / `emitInitializer()`) defeats `kdsp`'s core value proposition. The revised SPI separates three distinct paths:

1. **Default Authoring Path (Zero Hand-Written C++):** Developers implement `DspComponent` purely in Kotlin using `SignalScope` + state declarations; `kdsp:codegen` lowers the resulting IR automatically.
2. **Compiler / Backend SPI (Internal / Maintainers):** `NodeEmitter` / `CodegenBackend` in `kdsp:codegen` owns C++17 emission, SIMD, and target-specific lowering.
3. **Opt-In FFI Escape Hatch (`@UnsafeRawCpp`):** Wrapping an existing C/C++ library or hardware intrinsic is isolated behind `@RequiresOptIn` (`NativeCppComponent`), never part of the default `DspComponent` contract.

### 3.1 Default `DspComponent` Interface (Pure Kotlin)

```kotlin
interface DspComponent {
    /** Unique stable identifier, e.g. "com.example.svf" */
    val id: String

    /** Declarative state & DSP graph lowering in pure Kotlin */
    fun ModuleBuilder.build(audioInput: Signal, context: DspContext): Signal
}
```

### 3.2 Opt-In Raw C++ Escape Hatch (`@UnsafeRawCpp`)

```kotlin
@RequiresOptIn(
    message = "Raw C++ emission bypasses kdsp IR lowering and RT-safety checks.",
    level = RequiresOptIn.Level.WARNING,
)
annotation class UnsafeRawCpp

@UnsafeRawCpp
interface NativeCppComponent : DspComponent {
    val cppStructName: String
    val includes: List<String> get() = emptyList()
    fun emitCppStruct(): String
    fun emitInitializer(config: Map<String, Any>): String = "{}"
}
```

### 3.3 `Signal.CustomNode`, `DspContext` & `Source`

```kotlin
sealed interface Source {
    data object Input : Source
    data object Sidechain : Source
    data class AudioFile(val path: String) : Source      // [TODO: verify]
    data class Midi(val channel: Int? = null) : Source   // [TODO: verify]
    data class Automation(val paramKey: String) : Source
}

data class CustomNode(
    val component: DspComponent,
    val audioInput: Signal,
    val signalArgs: List<Signal> = emptyList(),
    val config: Map<String, Any> = emptyMap(),
) : Signal
```

### 3.4 `KdspFeature` Interface (Ktor-Style `install(...)`)

```kotlin
interface KdspFeature<TConfig : Any, TFeature : Any> {
    val key: String
    fun createConfig(): TConfig
    fun install(builder: PluginBuilder, configure: TConfig.() -> Unit): TFeature
}
```

Built-in features:
- `AudioPorts.Stereo` (default)
- `StatePersistence` (default: `CLAP_EXT_STATE`)
- `ParameterSmoothing(timeMs = 5f)` (default)
- `TailReporting(seconds = 2.0)` (auto-enabled when `Delay` is present)
- `Win32Ui { size(w, h); knob(param, label) }`

---

## 3.5 Responsibility Boundary Table

| Role | Owns | Does Not Own |
| --- | --- | --- |
| **Tier 1: Kernel / Signal Author** | Pure `SignalScope` math (`+`, `*`, `mix`, `clip`) & `DspContext` reads | State, parameters, host features, C++ |
| **Tier 2: `DspComponent` / Module Author** | `DspComponent` / `ModuleBuilder` subgraphs, parameters, `CustomNode` | Host `install(...)`, `Source` binding, C++ |
| **Tier 3: Plugin Author** | `kdspPlugin { install(...); dsp { source(...); output(...) } }` | Low-level C++ emission or CMake |
| **`kdsp:codegen` Core** | IR lowering, `NodeEmitter`, C++17 / CMake emission, RT-safe runtime | User DSP algorithms |

### Decision & Trade-Off Note

- **Gained:** Component authors stay 100% in Kotlin; `kdsp:codegen` can evolve C++ layout, SIMD, or add new targets (e.g., macOS/Linux) without breaking third-party `DspComponent`s.
- **Lost / Trade-off:** Custom C++ intrinsics require opting into `@UnsafeRawCpp` (`NativeCppComponent`), and debugging generated C++ still requires inspecting `build/kdsp/src/plugin.cpp`. `[TODO: verify]` IR optimization/inlining overhead vs. handwritten C++.

---

## 4. Validation Rules for SPI Components

`PluginGraph.collectValidationErrors()` enforces:
1. `component.id` is non-blank.
2. `component.cppStructName` matches `^[A-Za-z_][A-Za-z0-9_]*$`.
3. Two different `DspComponent` instances with different `id`s must **not** collide on `cppStructName`.
4. `audioInput` and all `signalArgs` are recursively walked for cycles and unknown `Param` keys.

---

## 5. C++ Codegen Mapping (`kdsp:codegen`)

```mermaid
flowchart LR
    Scan["1. Walk Signal Graph"] --> Collect["2. Collect Unique DspComponents"]
    Collect --> Dedupe["3. Emit Each cppStructName Once"]
    Dedupe --> Members["4. Emit Member Fields (comp_0, comp_1, ...)"]
    Members --> Lifecycle["5. Wire prepare(sr) & reset()"]
    Lifecycle --> Process["6. Emit comp_N.process(ch, in, args...)"]
```

For each `CustomNode` instance `N`:
- **Header:** Merge `component.includes` into `#include` block (deduplicated).
- **Struct:** Emit `component.emitCppStruct()` once per unique `cppStructName`.
- **Member:** `KdspSvf comp_0{ ... };`
- **Prepare:** `comp_0.prepare(sr);`
- **Reset:** `comp_0.reset();`
- **Process:** `comp_0.process(ch, <audioInputExpr>, <arg0Expr>, ...)`

---

## 6. Staged Implementation Plan

| Stage | Scope | Key Deliverables | Done When |
| --- | --- | --- | --- |
| **Stage 1** | `KdspFeature` & `install(...)` | `KdspFeature.kt` in `kdsp:core`, `dsp { ... }` block | `gain` & `echo` compile with `install(...)` |
| **Stage 2** | `module { ... }` composition | `PluginBuilder.module { ... }` | Multi-module plugin validates & exports |
| **Stage 3** | `DspComponent` & `CustomNode` SPI | `DspComponent.kt`, `CustomNode`, `CppGenerator` SPI loop | External `SvfComponent` compiles to `.clap`/`.vst3` |
| **Stage 4** | Migrate built-ins & docs | Port `Lowpass` & `Delay` to `DspComponent`; update Wiki | `CppGeneratorTest` + `:examples:echo:kdspPackage` pass |
