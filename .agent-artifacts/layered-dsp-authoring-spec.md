# `kdsp` Layered DSP & Component Authoring Specification

This specification defines `kdsp`'s **three-tier DSP authoring model**, ambient `DspContext`, unified `Source` abstraction, RT-safety enforcement strategy, and SPI touchpoints.

---

## 1. Ambient Context & Unified `Source` Model

### Ambient `DspContext` (Compose `MaterialTheme` / Exposed Pattern)

Host and session state are bound externally by the runtime/codegen layer and read inside DSL blocks via a scoped `DspContext` object—avoiding explicit parameter threading through every helper function:

```kotlin
object DspContext {
    val sampleRate: Signal          // Current host sample rate (Hz)
    val tempoBpm: Signal            // Host transport tempo (BPM) [TODO: verify CLAP_EVENT_TRANSPORT]
    val input: Signal               // Primary stereo audio input (alias for Source.Input)
    val sidechain: Signal           // Optional sidechain stereo input [TODO: verify]
}
```

### Unified `Source` Abstraction

All audio, MIDI, and event streams are modeled under `Source` so algorithms and graphs can reference live streams and offline/external inputs uniformly:

```kotlin
sealed interface Source {
    data object Input : Source
    data object Sidechain : Source
    data class AudioFile(val path: String) : Source          // Offline/asset sample buffer [TODO: verify]
    data class Midi(val channel: Int? = null) : Source       // Note/CC event stream [TODO: verify]
    data class Automation(val paramKey: String) : Source
}
```

Inside any `SignalScope` or `PluginBuilder`, `source(Source.Input)` (or `DspContext.input`) resolves a `Source` into a `Signal`.

---

## 2. Three-Tier Layering & DSL Sketch

### Tier 1 — Kernel / Signal DSL (`SignalScope`)

_Lowest level: pure extension functions on `Signal` within `@KdspDsl` `SignalScope`. Restricted to primitive operations (`+`, `_`, `gain`, `mix`, `clip`, `z1`, `exp`, `tanh`) and `DspContext` reads. No nested components, modules, or host side effects.\*

```kotlin
@DslMarker
annotation class KdspDsl

@KdspDsl
interface SignalScope {
    val context: DspContext
    fun Signal.gain(amount: Signal): Signal
    fun Signal.clip(min: Float = -1f, max: Float = 1f): Signal
    fun Signal.mix(wet: Signal, amount: Signal): Signal
}

// Pure Tier-1 kernel helper
fun SignalScope.softClip(input: Signal, drive: Signal): Signal =
    (input * drive).clip(-1f, 1f)
```

### Tier 2 — `DspComponent` & `DspModule` (Composable Layer)

_Stateful, parameterized units._

- **`DspComponent`**: The SPI contract for a stateful algorithm (allocates in `prepare`, clears in `reset`, processes in `process`). Cannot declare host-level `install(...)` features or `output(...)`.
- **`DspModule`**: A curated, reusable subgraph bundling parameters + `DspComponent`s + Tier-1 kernels (analogous to Ktor's `Application.module()`).

```kotlin
// Tier 2A: Default pure-Kotlin DspComponent (zero hand-written C++)
class SvfComponent(
    private val cutoff: Signal,
    private val resonance: Signal,
) : DspComponent {
    override val id = "com.example.svf"

    override fun ModuleBuilder.build(audioInput: Signal, context: DspContext): Signal {
        // Composed in pure Kotlin; kdsp:codegen lowers this to C++17 automatically
        return audioInput.lowpass(cutoff).gain(resonance)
    }
}

// Opt-in raw C++ escape hatch (only when wrapping external C++/SIMD libraries)
@OptIn(UnsafeRawCpp::class)
class NativeSvfComponent : NativeCppComponent {
    override val id = "com.example.svf.native"
    override val cppStructName = "KdspSvf"
    override fun emitCppStruct(): String = """
        struct KdspSvf {
            float ic1eq[2]{0.0f, 0.0f}, ic2eq[2]{0.0f, 0.0f};
            void prepare(double) {}
            void reset() { ic1eq[0]=ic1eq[1]=ic2eq[0]=ic2eq[1]=0.0f; }
            float process(int ch, float x, float cutoff, float res, double sr) { /* ... */ return x; }
        };
    """.trimIndent()
}

// Tier 2B: Reusable Module bundling parameters + components
fun ModuleBuilder.warmEchoModule(input: Signal): Signal {
    val tone = param("tone", 200f..12_000f, default = 4_000f)
    val feedback = param("feedback", 0f..0.9f, default = 0.35f)
    return input
        .lowpass(cutoff = tone)
        .delay(time = 350.ms, feedback = feedback)
}
```

### Tier 3 — Plugin Graph (`PluginBuilder`, Host Boundary)

_Top-level routing graph: installs host features, binds `Source` providers, composes modules, and declares `output(...)`._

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

    dsp {
        val dry = source(Source.Input)
        val wet = warmEchoModule(dry)
        output(dry.mix(wet, 0.5f))
    }
}.export(args)
```

---

## 3. Scope & Receiver-Boundary Matrix

| Capability                                | Tier 1: `SignalScope` | Tier 2: `DspComponent` / `ModuleBuilder` | Tier 3: `PluginBuilder`       |
| ----------------------------------------- | --------------------- | ---------------------------------------- | ----------------------------- |
| Primitive math (`+`, `*`, `clip`, `mix`)  | **Allowed**           | **Allowed**                              | **Allowed** (inside `dsp {}`) |
| Read `DspContext` (`sampleRate`, `input`) | **Allowed**           | **Allowed**                              | **Allowed**                   |
| Declare `param(...)`                      | **Forbidden**         | **Allowed** (`ModuleBuilder`)            | **Allowed**                   |
| Nest `DspComponent` / `CustomNode`        | **Forbidden**         | **Allowed**                              | **Allowed**                   |
| Bind `Source` (`Source.AudioFile`, etc.)  | **Forbidden**         | **Forbidden**                            | **Allowed**                   |
| `install(...)` host features / `ui { }`   | **Forbidden**         | **Forbidden**                            | **Allowed**                   |
| Declare `output(...)`                     | **Forbidden**         | **Forbidden**                            | **Required (1)**              |

---

## 4. Layering Hypothesis, Benchmarks & Enforcement Decision Record

### Efficiency Hypothesis: Real vs. Unverified

- **Real RT-safety risks:** Heap allocations, mutexes/locks, logging, or virtual dispatch inside the C++ `process()` loop.
- **Unverified assumption:** That _compile-time_ Kotlin composition (`ModuleBuilder` or `DspComponent` wrappers) degrades native runtime performance. Because `kdsp` compiles the Kotlin graph into flat, inlined C++17 structs at build time, Tier-2 composition has **zero** runtime overhead unless it emits un-inlined virtual calls or redundant state buffers.
- **`[TODO: benchmark]`**: Measure CPU/cycle cost of a 3-tier `Echo` graph vs. handwritten C++ (`scratch/m0-gain`) across 64/128/512-sample blocks at 48 kHz and 96 kHz.

### Enforcement Strategy Comparison

| Approach                     | Mechanism                                                                                                  | Pros                                                          | Cons                                                               |
| ---------------------------- | ---------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------- | ------------------------------------------------------------------ |
| **Compile-Time Type System** | Separate receiver interfaces (`SignalScope`, `ModuleBuilder`, `PluginBuilder`) + `@KdspDsl` (`@DslMarker`) | Zero setup, immediate IDE errors, prevents accidental nesting | Cannot detect non-RT-safe C++ inside raw `emitCppStruct()` strings |
| **Static Analysis / Lint**   | Detekt/KtLint rules or Kotlin compiler plugin                                                              | Can flag banned APIs (e.g., `println`, `File`)                | Higher maintenance, delayed feedback                               |
| **Hybrid (Recommended)**     | **Compile-time `@KdspDsl` scopes** for Kotlin + **C++ static/compile checks** for `DspComponent`           | Best ergonomics; catches scope leaks at edit time             | Requires `[TODO: verify]` C++ lint (e.g., clang-tidy RT checks)    |

**Decision:** Use **Compile-Time Receiver Scopes + `@KdspDsl`** as the default enforcement mechanism. Provide an explicit `@OptIn(UnsafeRawCpp::class)` escape hatch on `NativeCppComponent.emitCppStruct()` for low-level C++ authors.

---

## 5. SPI Touchpoints

1. **Discovery & Registration:** `DspComponent` implementations are referenced directly in Kotlin (`CustomNode(component, ...)`) or registered via `ServiceLoader` / `KdspFeature` for auto-wiring. `[TODO: verify]` `ServiceLoader` needs for external KMP/JVM jars.
2. **Validation Hooks:** `PluginGraph.validate()` checks unique `cppStructName`s (for `NativeCppComponent`), valid C++ identifiers, acyclic signal routing, and declared `param` keys before codegen runs.
3. **Lifecycle Hooks:** `CppGenerator` lowers pure-Kotlin `DspComponent`s to IR, deduplicates any `NativeCppComponent.emitCppStruct()`, and wires `prepare(sr)`, `reset()`, and `process(ch, ...)` into the generated `CLAP` / `VST3` / `Standalone` binary.
