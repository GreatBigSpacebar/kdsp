# kdsp implementation plan

Finalized Implementation Plan · 23 December 2026 · builds on the architecture and gap analysis (commit f77ed8d), the MVP technical plan, and the Ktor-inspired DSL & Extensible Component SPI plan.

## 1. Scope, evidence and decisions

This plan turns the MVP into buildable work: a Kotlin library and compiler that emits small, self-contained native CLAP and VST3 effects, a CLI, and the VSTBuilder desktop editor. The MVP proof remains the parallel-filter ducker with an optional sidechain.

**Evidence status.** Statements about the existing repository come from the gap analysis and have not been re-verified here. Code listings are design sketches that have not been compiled. Numeric performance figures are proposed budgets, not measurements.

### 1.1 Additions to the MVP plan

| Addition | Reason |
| --- | --- |
| The library is usable without VSTBuilder | DSL, compiler and runtime form the product; the GUI is one client |
| Ktor-Inspired `install(...)` Feature DSL | Clean, modular capability configuration (`AudioPorts`, `StatePersistence`, `Win32Ui`, `TailReporting`) |
| Custom Component SPI (`DspComponent`) | Developers can define custom DSP nodes and C++ algorithms without editing core compiler source |
| Plugin UI is optional per plugin | A headless build omits `clap.gui` and all GUI object code; the host draws generic controls |
| `kdsp` CLI | Project scaffolding, toolchain diagnosis, build, validate, install |
| Clap-first static linking | Each shipped binary is self-contained; a VST3 never needs a separately installed CLAP |
| VST2 excluded | The MIT-licensed VST 3.8 SDK does not include the VST 2 API |
| Explicit sidechain source parameter | A DAW gives a plugin no dependable signal that a sidechain is unrouted (section 6.5) |

### 1.2 Confirmed Architectural Decisions

All proposed architectural decisions have been reviewed, accepted, and finalized:

| ID | Confirmed Decision | Rationale |
| --- | --- | --- |
| **D1** | **The graph document (`*.kdsp.json`) is the single source of truth**; Kotlin is generated from it via KotlinPoet. | Eliminates the need to execute untrusted code for GUI canvas edits and avoids destructive parsing of hand-written Kotlin source code. |
| **D2** | **Topology is fixed at export**; graph routing is static at compile time. | Real-time audio threads avoid locks, allocations, or dynamic pointer re-routing; dynamic patching requires a realtime JIT engine outside MVP scope. |
| **D3** | **One self-contained binary per plugin with statically linked runtime (`/MT`).** | Eliminates external DLL installation dependencies, ABI version conflicts, and installer sequence failures. |
| **D4** | **Windows x64 only, SSE2 baseline.** | Maximizes CPU compatibility without requiring runtime dispatch or AVX2 assumptions on legacy machines. |
| **D5** | **32-bit float audio ports, 64-bit parameter values.** | Aligns with standard DAW audio processing pipelines while preventing precision loss in parameter automation smoothing. |
| **D6** | **Existing parameter IDs are preserved** via deterministic FNV-1a hashing (`parameterIdFromKey`), subject to the M0 VST3 range validation check (section 7.2). | Preserves backward compatibility with saved DAW project automation across version releases. |

## 2. Third-party stack

Pin every native dependency by commit SHA or archive SHA-256. Record the pins in one file, `kdsp/versions.properties`, and generate every other version reference from it. This closes the CLAP 1.2.2 versus 1.2.11 split.

### 2.1 Shipped inside plugins

| Component | Pin to start with | License | Use |
| --- | --- | --- | --- |
| CLAP headers | 1.2.11 (5 December 2026), or the revision the pinned wrapper is tested against | MIT | Plugin ABI |
| clap-wrapper | 0.18.0, verified in M0 | MIT | VST3 projection and standalone host |
| VST3 SDK | 3.8.x | MIT | Required by the VST3 wrapper |
| kdsp runtime | In-repo | Project license | DSP, parameters, state, CLAP glue |

No JUCE, no general DSP framework, no JVM. Include each license notice in the installer. The VST name and logo are optional under MIT; using them brings Steinberg's trademark rules.

### 2.2 Build and host side

| Component | License | Use and constraint |
| --- | --- | --- |
| Kotlin 2.5.0 | Apache-2.0 | DSL, compiler, CLI, editor |
| Compose Multiplatform 1.13.0 | Apache-2.0 | VSTBuilder UI; confirm compatibility with the Kotlin pin |
| kotlinx.serialization, kotlinx.coroutines | Apache-2.0 | Document JSON; process and UI concurrency |
| Clikt | Apache-2.0 | CLI parsing |
| KotlinPoet | Apache-2.0 | `Patch.kt` emission |
| CMake 3.28 or later, Ninja | BSD-3, Apache-2.0 | Native build |
| MSVC Build Tools (v143 or later), Windows SDK | Microsoft terms | Installed by the user; do not redistribute |
| Catch2 v3 | BSL-1.0 | Native unit tests |
| clap-validator | MIT | CLAP conformance |
| pluginval | GPL-3.0 | VST3 validation, run as a separate tool and never linked |
| Inno Setup | Inno Setup license | Existing installer path; check terms before commercial use |

**Standalone audio.** Use the wrapper's standalone target. Releases from 0.17.0 provide native WASAPI and WinMM, so RtAudio is unnecessary. Leave ASIO out of the MVP: its SDK is GPLv3 or a separate proprietary license.

## 3. System architecture

```
Patch.kt (Ktor-style DSL) --describe--> GraphDocument <--edit-- VSTBuilder / CLI
                                              |
                        validate -> flatten -> normalize -> prune
                                              |
                        manifest -> schedule -> KernelIR (Component SPI)
                                              |
                        C++ emitter + CMake emitter
                                              |
                  CMake + Ninja + cl.exe (child processes of the JVM)
                                              |
                  static impl lib -> .clap / .vst3 / standalone .exe
```

The JVM does not produce machine code. It writes C++ text and CMake files, starts the installed native toolchain as a child process, streams its output and collects the binaries. "Compiling while the app runs" means exactly this.

### 3.1 Modules and dependency rules

| Module | Contents | May depend on |
| --- | --- | --- |
| `kdsp/core` | Document, types, component descriptors, Feature SPI (`KdspFeature`), Ktor-style DSL, diagnostics, validation | stdlib, serialization |
| `kdsp/codegen` | Passes, KernelIR, C++, CMake and Kotlin emitters, Component SPI Registry | `core` |
| `kdsp/toolchain` (new) | Toolchain discovery, process runner, compiler-output parser, export jobs | `core`, `codegen` |
| `kdsp/runtime` | C++17 headers and `.cpp` files | CLAP headers only |
| `kdsp/cli` (new) | `kdsp` command | `core`, `toolchain` |
| `build-logic/kdsp-gradle` | Gradle tasks as thin adapters | `toolchain` |
| `shared`, `desktopApp` | Editor state and Compose UI | `core`, `toolchain` |

Add an architecture test that fails if `core` imports Compose, AWT, `java.io.File` process APIs or platform packages. The CLI, Gradle plugin and editor call the same `ExportJob`, so their outputs cannot drift.

## 4. Document model, Ktor-Inspired DSL & Component SPI

### 4.1 Types

```kotlin
@Serializable enum class Signal { AUDIO, CONTROL, NOTE }      // NOTE reserved
@Serializable enum class Layout { MONO, STEREO }
@Serializable data class PortSpec(
    val id: String, val signal: Signal, val layout: Layout,
    val optional: Boolean = false, val normalledTo: PortRef? = null,
    val sidechain: Boolean = false)
@Serializable data class PortRef(val node: NodeId, val port: String)
@Serializable data class Connection(val from: PortRef, val to: PortRef, val depth: Float = 1f)
@Serializable data class Node(
    val id: NodeId, val type: String, val typeVersion: Int,
    val values: Map<String, Double> = emptyMap())
@Serializable data class GraphDocument(
    val schema: Int, val plugin: PluginMeta,
    val installedFeatures: List<String> = emptyList(),
    val modules: List<ModuleDef>, val nodes: List<Node>,
    val connections: List<Connection>, val exposed: List<ExposedParam>,
    val layout: Map<NodeId, Point> = emptyMap())
```

Rename the signal enum or the existing `Signal` DSL class so the two do not collide. `depth` is reserved for modulation edges and must be 1 in the MVP. `Signal.CONTROL` in the MVP is a mono stream evaluated every sample; control-rate decimation is a later optimization that must not change the document.

### 4.2 Document rules

- IDs match `[A-Za-z][A-Za-z0-9_]{0,63}`. `/` is reserved for flattened paths.
- Each input takes at most one connection. Summing is an explicit `mix` or `sum` node. Outputs fan out freely.
- Serialization is canonical: nodes sorted by ID, connections by (to, from), fixed key order, LF line endings, no timestamps.
- Unknown fields are an error within a schema version. Each schema bump ships a pure `vN -> vN+1` migration with a fixture test.
- Layout never affects generated code.

### 4.3 Component descriptors & Custom SPI

One descriptor per primitive replaces edits to four files. Developers can register custom components via the `ComponentRegistry` SPI without modifying `kdsp:core` or `kdsp:codegen`.

```kotlin
interface Component {
    val type: String; val version: Int
    val ports: List<PortSpec>
    val params: List<ParamSpec>   // range, default, unit, taper, smoothing, stepped
    val runtimeHeader: String     // e.g. "kdsp/svf.hpp"
    fun validate(node: Node, diag: DiagnosticSink)
    fun lower(node: Node, b: KernelBuilder)   // state, prepare, control, per-sample ops
    fun tailSamples(node: Node, sampleRate: Double): TailSpec
    fun latencySamples(node: Node, sampleRate: Double): Int
}
```

MVP component set:

| Type | Inputs to outputs | Parameters |
| --- | --- | --- |
| `audio_in`, `sidechain_in`, `audio_out` | Host boundary, stereo | None |
| `gain` | audio, optional control to audio | gain dB |
| `lowpass1` | audio to audio | cutoff Hz (preserves today's sound) |
| `svf` (via SPI) | audio to audio | mode (fixed at export), cutoff, Q |
| `drive` | audio to audio | drive dB, output dB |
| `delay` | audio to audio | time (fixed maximum), feedback |
| `mix` | N audio to audio | per-input gain, or dry/wet law |
| `balance` | stereo to stereo | position |
| `envelope` | audio to control | attack, release, stereo link |
| `ducker_gain` | control to control | amount |
| `vca` | audio, control to audio | None |

### 4.4 Ktor-Inspired DSL (`install` & `dsp` Scopes)

Plugins use a Ktor-inspired feature installation model (`install(...)`), structured `dsp { ... }` processing blocks, and modular `module("name") { ... }` scopes.

```kotlin
// 1. Reusable Filter Module Scope
val FilterModule = module("filter") {
    val input = audioIn("in")
    val cutoff = param("cutoff", 20.hz..20.khz, default = 1.khz, taper = Log)
    val drive = param("drive", 0.db..24.db, default = 0.db)
    audioOut("out", svf("svf", drive("drv", input, drive), cutoff, mode = LowPass))
}

// 2. Main Plugin Definition with Feature Installation & DSP Processing
fun main(args: Array<String>) = kdspPlugin(
    id = "dev.example.ducker",
    name = "Ducker",
) {
    install(AudioPorts.Stereo)
    install(StatePersistence)
    install(TailReporting)
    install(Win32Ui) {
        size(320, 190)
        knob("amount", label = "Ducking Amount")
    }

    val amount = param("amount", 0f..1f, default = 0.5f)

    dsp {
        val main = audioIn("main")
        val key = sidechainIn("key", normalledTo = main)
        val low = use(FilterModule, "low", main) { set("cutoff", 400.hz) }
        val high = use(FilterModule, "high", main) { set("cutoff", 4.khz) }
        val sum = mix("sum", low.out to (-6).db, high.out to (-6).db)
        val env = envelope("env", key, attack = 5.ms, release = 120.ms)
        audioOut("out", vca("vca", sum, duckerGain("duck", env, amount)))
    }
}.export(args)
```

Use `@DslMarker` to stop nested scopes leaking. Units are `@JvmInline value class` types (`Hz`, `Db`, `Ms`), so a time cannot be passed as a frequency. `kdspPlugin { }` returns a `GraphDocument`; no C++ concept appears in the user DSL.

### 4.5 Feature Architecture (`KdspFeature`)

Features encapsulate plugin capabilities:

```kotlin
interface KdspFeature<TConfig : Any, TFeature : Any> {
    val key: String
    fun createDefaultConfig(): TConfig
    fun install(pipeline: PluginPipeline, configure: TConfig.() -> Unit): TFeature
}
```

- **`AudioPorts`**: Configures main audio bus layout (Stereo, Mono) and optional sidechain ports.
- **`StatePersistence`**: Enables `CLAP_EXT_STATE` binary state saving and loading.
- **`Win32Ui`**: Configures custom Win32 GUI window size and knob bindings (emits `CLAP_EXT_GUI`). Headless plugins omit `install(Win32Ui)`, ensuring zero GUI code is linked into native binaries.
- **`TailReporting`**: Enables `CLAP_EXT_TAIL` reporting computed automatically from DSP delay lines.

### 4.6 Custom Component SPI (`CustomNode` & `DspComponent`)

Developers can extend `kdsp` with custom DSP components (written in C++ or supplied as headers) without modifying core compiler sources:

1. **`DspComponent` Interface**: Defines the C++ state struct, `prepare`, `reset`, and per-sample `process` code snippets.
2. **Component Registration**: Registered in `ComponentRegistry` during compiler initialization.
3. **DSL Extension**: Developers expose a Kotlin extension function on `Signal` (e.g. `Signal.svfLowpass(...)`).
4. **Codegen Lowering**: `CppGenerator` iterates over `ComponentRegistry`, emits required `#include`s and state structs once, and wires their per-sample ticks into `KernelIR`.

### 4.7 Smart values

`ValueParser` is pure and locale-independent: `number [k] unit?`, case-insensitive units `Hz`, `dB`, `ms`, `s`, `%`. `3kHz` is 3000, `0.5 s` is 500 ms, and a unit of the wrong dimension is an error. The same table-driven test vectors run against the Kotlin parser and the C++ `text_to_value`, which currently relies on `atof`.

## 5. Compiler pipeline

Each pass is a pure function `(input) -> Result<output, List<Diagnostic>>`. A diagnostic carries `code` (stable, such as `KDSP1203`), severity, stage, node path, port, source location and message.

| Pass | Work | Representative errors |
| --- | --- | --- |
| Validate | Features installed, Component exists and version matches, types and layouts, required inputs, ranges, finite values, ID rules, ID hash collisions | Unknown type, mono to stereo without adapter, NaN default |
| Flatten | Expand modules recursively, path IDs `low/svf`, namespaced parameter keys | Recursive module, depth over 16 |
| Normalize | Resolve compile-time normals, insert explicit layout adapters | Normal cycle |
| Prune | Reverse reachability from audio outputs | Warning per removed node and exposed parameter |
| Manifest | Derive buses, parameters, latency, tail, required headers from installed features | Removed bus or parameter since last export |
| Schedule | Kahn's algorithm with a priority queue keyed by path ID | Cycle without a delay node, with the cycle listed |
| Lower | Component SPI ops into KernelIR | Size limit exceeded |

**Feedback.** A delay is split into `delayRead` (no same-sample dependency) and `delayWrite`, which breaks the cycle in the schedule. Minimum loop delay is one sample. Run cycle detection (Tarjan) before scheduling so the diagnostic names the loop.

**Limits.** Default caps of 2,048 flattened nodes, 1,024 parameters and 16 MiB of total delay memory per instance. Exceeding one is a diagnostic, not a hung build.

**Manifest compatibility.** `manifest.lock.json` is committed with the project. Removing a parameter or bus, changing a range, a stepped count, or the plugin ID fails export unless `--accept-breaking` is given. A normalized automation lane changes meaning when a range changes, even though the ID survives.

```json
{ "pluginId": "dev.example.ducker", "stateVersion": 1,
  "installedFeatures": ["AudioPorts.Stereo", "StatePersistence", "TailReporting", "Win32Ui"],
  "audioIn": [{"id":"main","channels":2},{"id":"key","channels":2,"sidechain":true}],
  "audioOut": [{"id":"out","channels":2}],
  "params": [{"id":123456,"key":"low/cutoff","min":20,"max":20000,"default":400,"taper":"log"}],
  "latency": 0, "notePorts": [] }
```

## 6. C++ generation

### 6.1 KernelIR

Do not concatenate C++ from the graph. Lower to a small typed IR, then print it.

```kotlin
sealed interface Stmt
data class Declare(val v: Var, val expr: Expr) : Stmt
data class CallOp(val out: List<Var>, val obj: StateRef, val method: String, val args: List<Expr>) : Stmt
data class Output(val port: Int, val channel: Int, val expr: Expr) : Stmt
data class Kernel(
    val state: List<StateDecl>, val prepare: List<Stmt>, val reset: List<Stmt>,
    val control: List<Stmt>,   // every kControlInterval samples
    val sample: List<Stmt>,    // every sample
    val tail: TailSpec, val latency: Int)
```

Every node output is assigned once to a named local and read any number of times. This removes the reused-filter bug and the exponential source growth by construction. Constant folding and dead-store removal are enough optimization; leave the rest to the C++ compiler.

### 6.2 Generated file set

| File | Content | Changes when |
| --- | --- | --- |
| `plugin_kernel.hpp` | State struct and `processSample` | DSP topology changes |
| `plugin_manifest.hpp` | `constexpr` descriptor, param table, bus table | Metadata or contract changes |
| `plugin_entry.cpp` | Instantiates `kdsp::clap::Plugin<Kernel, Manifest>` and `clap_entry` | Rarely |
| `CMakeLists.txt`, `kdsp_plugin.cmake` | Fixed template plus generated variables | Formats or sources change |
| `generation.json` | Compiler version, document hash, file hashes | Every export, excluded from determinism comparison |

All host-facing boilerplate is hand-written template code in the runtime. The generator emits only what differs between plugins. Write a file only when its bytes change, so Ninja rebuilds incrementally.

### 6.3 Shape of the emitted kernel

```cpp
struct Kernel {
  kdsp::Drive    low_drv[2],  high_drv[2];
  kdsp::Svf      low_svf[2],  high_svf[2];
  kdsp::EnvPeak  env;

  inline void processSample(const Frame& in, Frame& out,
                            const Controls& c) noexcept {
    const float key = std::max(std::fabs(in.key[0]), std::fabs(in.key[1]));
    const float e   = env.tick(key);
    const float g   = 1.0f - c.amount * std::min(e, 1.0f);
    for (int ch = 0; ch < 2; ++ch) {
      const float x  = in.main[ch];
      const float lo = low_svf[ch].lowpass(low_drv[ch].tick(x, c.low_drive));
      const float hi = high_svf[ch].lowpass(high_drv[ch].tick(x, c.high_drive));
      out.main[ch] = (lo * c.mix_a + hi * c.mix_b) * g;
    }
  }
};
```

The clamp on the envelope matters: an input above 0 dBFS would otherwise drive the gain negative and invert polarity.

### 6.4 Emission rules

- Identifiers: `n_<sanitized path>_<8 hex of path hash>` where sanitizing could collide. User strings never become identifiers directly.
- String literals: one escaping function. Escape quote, backslash and control characters with three-digit octal; compile with `/utf-8`. Separate escapers for CMake and Inno Setup, each fuzzed.
- Float literals: reject NaN and infinity; emit the shortest round-trip form with an `f` suffix; never use locale-sensitive formatting.
- Ordering: every collection is sorted by path ID before emission. No absolute paths or timestamps in compared files.
- Plugin name, ID, version and vendor come only from `PluginMeta`; `kdsp { }` in Gradle may not redeclare them.

### 6.5 Sidechain Semantics & Explicit Key Source (Confirmed & Adopted)

Two cases look alike and must be kept apart:
1. **Graph-time unwired:** The document connects nothing to the sidechain, so normalization resolves the detector to the main input, pruning removes the bus, and no second port is emitted.
2. **DAW-time unrouted:** The bus exists but the user routed nothing to it in the DAW mixer. The host typically supplies silence. Routing is never inferred from silence, which would flip the detector during quiet passages.

**Confirmed & Adopted Design:** An explicit stepped parameter, **Key source: Internal / External** (default Internal), is automatically emitted whenever a sidechain bus survives pruning. When set to *Internal*, the detector processes the main audio input; when set to *External*, it processes the sidechain audio bus.

## 7. Runtime, host interface and state

### 7.1 CLAP surface for the MVP

| Extension or behavior | Requirement |
| --- | --- |
| `clap.audio-ports` | From the manifest (`AudioPorts` feature); main ports flagged `CLAP_AUDIO_PORT_IS_MAIN`; sidechain is a second input |
| `clap.params` | Values, text conversion with units, `flush` |
| `clap.state` | Versioned binary format (7.4, enabled by `StatePersistence` feature) |
| `clap.latency`, `clap.tail` | Computed from the kernel and current sample rate (`TailReporting` feature) |
| `clap.gui` | Only for plugins installed with `Win32Ui` feature |
| Note ports | Not exposed |

`init` queries host extensions. `activate(sampleRate, minFrames, maxFrames)` performs every allocation and computes coefficients. `reset` clears filter, delay and envelope state without allocating. `process` tolerates zero frames, missing buses, fewer channels than declared, and in-place buffers: read all inputs for a frame before writing any output.

### 7.2 Parameter identity

Keys are `instancePath/paramKey`, hashed with the existing `parameterIdFromKey`. The compiler rejects collisions and the value `CLAP_INVALID_ID`. **M0 check:** VST3 reserves part of the 32-bit parameter ID space for hosts. Verify how the pinned wrapper maps CLAP IDs and whether existing hashes can land in the reserved range. Settle this before any release, because changing IDs later breaks automation. Treat the CLAP plugin ID and VST3 class ID as immutable and record both in the manifest lock.

### 7.3 Events and sample accuracy

```cpp
uint32_t frame = 0, ev = 0;
while (frame < nframes) {
  while (ev < nev && timeOf(ev) <= frame) handleEvent(ev++);
  const uint32_t next = ev < nev ? std::min(timeOf(ev), nframes) : nframes;
  renderSpan(frame, next);   // control ticks use an absolute sample counter
  frame = next;
}
while (ev < nev) handleEvent(ev++);
```

Ignore events from foreign namespaces. The control-rate counter persists across blocks, so output does not depend on the host’s block size.

### 7.4 State format

```
char[4]  magic   = 'KDSP'
u16      format  = 1          (little-endian throughout)
u16      flags   = 0
u32      count
count x { u32 paramId; f64 value }
```

- Loop on `read` and `write` until complete; a return of 0 before completion is truncation, a negative return is an error.
- Parse into a temporary snapshot and apply only after the whole stream validates. A corrupt state leaves the current sound untouched.
- Bound `count` before use, ignore unknown IDs, default missing ones, clamp out-of-range values, replace non-finite values with defaults.
- A newer `format` returns failure.
- Legacy headerless data is accepted only if the magic is absent and the length equals exactly four times the legacy parameter count. Skip this path if nothing was ever released.

### 7.5 Threading model

| Data | Writer | Reader | Mechanism |
| --- | --- | --- | --- |
| Parameter base values | Audio (host events), main (GUI, state) | Both | `std::atomic<float>`, assert `is_always_lock_free` |
| GUI edit and gesture order | Main | Audio | Fixed-capacity SPSC ring |
| State snapshot | Main | Audio | Lock-free triple buffer, swapped at a block boundary |
| Smoothed values, DSP state | Audio only | Audio only | No sharing |
| UI refresh | Audio | Main | Dirty flag, polled by a GUI timer |

The snapshot prevents a preset load from being half applied within one block. A GUI edit pushes `GESTURE_BEGIN`, `PARAM_VALUE` and `GESTURE_END` to `out_events` from the audio thread or `flush`, and calls `request_flush` so edits work while the transport is stopped. If the ring is full, keep the latest value and never drop a gesture end. After a GUI or preset change, mark the host state dirty on the main thread.

### 7.6 Format adapters

Use clap-wrapper’s clap-first arrangement: one static implementation library linked into each format target. Confirm function and argument names against the pinned tag.

```cmake
add_library(${NAME}_impl STATIC plugin_entry.cpp)
target_link_libraries(${NAME}_impl PUBLIC clap kdsp_runtime)
make_clapfirst_plugins(
  TARGET_NAME ${NAME}
  IMPL_TARGET ${NAME}_impl
  ENTRY_SOURCE clap_export.cpp
  OUTPUT_NAME "${KDSP_OUTPUT_NAME}"
  BUNDLE_IDENTIFIER "${KDSP_ID}"
  BUNDLE_VERSION "${KDSP_VERSION}"
  PLUGIN_FORMATS CLAP VST3 STANDALONE)
```

Build `clap_export.cpp` from the pinned template. The M0 spike must prove VST3 sidechain routing, bus activation, state reload and automation in FL Studio and one other VST3 host.

### 7.7 Plugin UI

For the MVP, repair the existing Win32 knob view and do not add widget types. Register the window class against the plugin DLL’s own module handle with a name that includes a hash of the plugin ID, and unregister it at entry deinit. Implement parent, size and scale correctly, double-buffer painting, and destroy timers before the plugin instance. Headless builds (omitting `install(Win32Ui)`) link none of this.

After the MVP, prototype a retained widget layer on Direct2D and DirectWrite against MIT-licensed audio UI libraries such as Visage, and compare binary size, GPU resource behavior with many open editors, and DPI handling. A web view per plugin conflicts with the non-bloat goal.

## 8. DSP specification

### 8.1 Conventions

Audio and state are `float`. Coefficients are computed in `double` and stored as `float`. All time constants derive from the active sample rate. Primitives are header-only, `noexcept`, allocation-free after `prepare`, with `prepare`, `reset`, `setTarget` and `tick`.

### 8.2 Filters

**`lowpass1`** keeps the current recurrence, `y += a (x - y)` with `a = 1 - exp(-2 pi fc / fs)`, so existing projects sound unchanged. At 1 kHz and 48 kHz, `a` is about 0.123.

**`svf`** is the trapezoidal (zero-delay feedback) state-variable filter in Andrew Simper’s form (ported via the Component SPI). It stays well behaved under fast modulation, unlike a direct-form biquad.

```cpp
// control tick: g = tan(pi*fc/fs), k = 1/Q
a1 = 1 / (1 + g*(g + k));  a2 = g*a1;  a3 = g*a2;
// per sample
v3 = x - ic2;
v1 = a1*ic1 + a2*v3;
v2 = ic2 + a2*ic1 + a3*v3;
ic1 = 2*v1 - ic1;
ic2 = 2*v2 - ic2;
// low = v2, band = v1, high = x - k*v1 - v2
```

Clamp `fc` to 10 Hz through 0.45 `fs` and `Q` to 0.1 through 20. Interpolate `a1..a3` linearly between control ticks.

### 8.3 Drive

Waveshaper `tanh(pre * x)` with first-order antiderivative antialiasing:

```
F(u) = ln(cosh u) = |u| + log1p(exp(-2|u|)) - ln 2
y[n] = (F(u[n]) - F(u[n-1])) / (u[n] - u[n-1])     if |u[n] - u[n-1]| > eps
y[n] = tanh((u[n] + u[n-1]) / 2)                    otherwise
```

Evaluate in `double` and tune `eps` against a precision test. First-order ADAA adds about half a sample of delay and some high-frequency rolloff. That cannot be reported as integer latency and will color a parallel dry path, so null-test the 0 dB drive case and give the node a bypass that is chosen at export. Oversampling is post-MVP and, when added, must report latency and delay-compensate parallel branches.

### 8.4 Envelope, ducking, mixing

- Detector: peak, stereo-linked by maximum. `c = exp(-1 / (tau * fs))`; use the attack coefficient when `x > env`, otherwise release; `env = c*env + (1-c)*x`.
- Ducker gain: `1 - amount * clamp(env, 0, 1)`. A threshold and ratio design in dB is a later component with its own type ID.
- Sum: per-input linear gain, no automatic normalization.
- Dry/wet: linear crossfade, because processed and dry signals are correlated. Offer equal-power as an explicit mode.
- Stereo balance: unity at center, attenuating the opposite side. Mono-to-stereo pan uses the constant-power sin/cos law.

### 8.5 Delay and tail

Power-of-two ring buffer with mask indexing, sized in `activate` from the maximum time. Offer wet or dry/wet output so an echo keeps its dry signal. Limit feedback magnitude to 0.99 and flush the loop state. For delay `D` samples and feedback `g`, the 60 dB tail is `D * ceil(ln 0.001 / ln |g|)`, or `D` when `g` is zero. Graph tail is the longest path sum, saturating below CLAP’s infinite-tail threshold. Time modulation and fractional interpolation are post-MVP.

### 8.6 Smoothing

| Parameter kind | Law | Default time |
| --- | --- | --- |
| Gain, mix, amount | Linear ramp on the linear gain | 5 to 20 ms |
| Frequency | One-pole in log2 domain | 20 ms |
| Stepped or enum | Switch with a short crossfade where audible | 5 ms |
| Delay time | Fixed at export in the MVP | None |

Smoothers snap on `activate` and `reset`. Host automation and preset loads during playback ramp. Skip coefficient work once a value has converged. The MVP keeps base value and modulation separate and clamps once, after summing them.

## 9. Performance

### 9.1 Proposed budgets

Calibrate these on a named reference machine in M3, then treat them as regression limits.

| Measure | Initial budget |
| --- | --- |
| Ducker at 48 kHz, 64-sample blocks | Under 0.5% of one core |
| Same at 192 kHz, 32-sample blocks | Under 3% of one core |
| Worst block time | Under 3 times the median, including during automation |
| Stripped `.clap` | Under 1 MB headless, under 2 MB with UI |
| Instance creation and activation | Under 20 ms headless |
| Incremental export after a DSP edit | Under 15 s; clean build under 90 s |

### 9.2 Techniques, in order of value

1. Emit one monomorphic inline kernel: no virtual calls, function pointers or graph interpretation per sample.
2. Compute `exp`, `tan` and dB conversion only at control ticks. Today `KdspLowpass` calls `std::exp` per sample per channel.
3. Start with `kControlInterval = 32` samples and interpolate.
4. Keep hot state contiguous; delay buffers live separately.
5. Vectorize only after profiling. Processing left and right together in one SSE register is the likely first gain; a per-sample feedback graph limits block vectorization.
6. Build flags: `/O2 /GL /LTCG /Gw /Gy /OPT:REF /OPT:ICF`, `/fp:precise`, static CRT `/MT`. Do not use `/fp:fast`, which can defeat non-finite checks.

Measure with a native benchmark that renders fixed noise through each generated kernel and reports nanoseconds per frame (median and 99.9th percentile), then confirm with profiling in a real host.

## 10. Safety

### 10.1 Realtime rules

Inside `process` and `flush`: no allocation or free, locks, file or console I/O, system calls that can block, exceptions, unbounded loops or waits, or first-use static initialization.

Enforce by linking the runtime and each test kernel into a harness that overrides global `operator new` and `delete` and fails on any use during `process`. A host-side override cannot see allocations inside a statically linked plugin DLL, so test the static implementation library. Because the DSP headers are portable, an additional Linux CI job can run them under Clang’s RealtimeSanitizer, which also catches blocking calls.

### 10.2 Numerical safety

- Set flush-to-zero and denormals-are-zero with an RAII guard on entry to `process`, and restore the host’s control word on exit.
- Sanitize at the input boundary: replace non-finite samples with zero. Check recursive state once per block and reset a node that became non-finite, so one bad sample cannot poison a delay line permanently.
- Divisions and logarithms in components have explicit domain guards.
- No hidden output limiter; report overs in tests.

### 10.3 Memory and input safety

- Compile with `/W4 /WX` on runtime and generated code, `/sdl`, `/guard:cf`; run AddressSanitizer on all native tests.
- Fuzz state loading and text-to-value parsing. Both receive untrusted bytes from project files.
- No exception may cross the C ABI; `activate` returns failure.
- Support many instances: no mutable globals.

### 10.4 Build-time trust

Describing a `Patch.kt` executes it, and Gradle and CMake projects can run arbitrary commands. Before first opening a project not created on this machine, show a trust prompt. A graph JSON file alone must be safe to open: the parser bounds size and depth, and no field is ever treated as a path or command. Export paths are canonicalized and confined to the chosen output folder.
