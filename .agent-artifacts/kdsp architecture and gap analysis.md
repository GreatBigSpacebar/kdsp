# kdsp architecture and gap analysis

Review of GreatBigSpacebar/kdsp at commit f77ed8d · 23 December 2026 · no repository files changed

## Executive summary

kdsp is a clean, small prototype of a **single-path stereo effect compiler**: a Kotlin DSL builds an expression tree, and one generator turns it into a CLAP plugin in C++. Components, Modules, routed Graphs and the VSTBuilder GUI do not exist yet.

**Top 3 strengths**

1. **Right runtime split.** Kotlin runs only at build time and the plugin is plain C++, so there is no JVM or garbage collector on the audio thread.
2. **Small, pure core.** `PluginGraph` is immutable, collects all validation errors at once, and has no GUI or platform dependencies. Parameter IDs come from keys, not declaration order.
3. **Working path to binaries.** Gradle tasks and a CLI cover export, CMake build, packaging and validator runs. `process()` does sample-accurate parameter events with no allocation or locks.

**Top 3 blockers**

1. **Reused stateful nodes produce wrong audio.** `f + f`, where `f` is a lowpass, advances the filter twice per sample. This blocks parallel routing and multiband work.
2. **Saved projects are tied to declaration order.** `state_save` writes bare floats, so reordering two parameters swaps their values on reload.
3. **The model is a tree, not a graph.** `Signal` has no node identity, typed ports, multiple outputs or events, so MIDI, sidechain, modulation and GUI round-trip have nowhere to attach.

## What was verified

I compiled `core` and `codegen` with Kotlin 2.2.0 (the repo pins 2.5.0), built the generated C++ with g++ against CLAP 1.2.6 headers on Linux, and drove it from a minimal host.

| Test | Result |
| --- | --- |
| Save state with parameters `a, b`; load into a build declaring `b, a` | Values swapped |
| 1 kHz lowpass `f + f`, first output sample for input 1.0 at 48 kHz | 0.353; correct value is 0.246 |
| Delay `d + d` | Same delay line processed twice per sample, which by the same mechanism halves the delay time |
| Plugin name containing a double quote | Generated C++ does not compile |
| `s = s + s` repeated 20 times | 25 MB of generated source |

Not tested: the repo’s own test suite, Gradle tasks, MSVC builds, the Win32 GUI, or any DAW. Findings on those come from reading the code.

## Gap matrix

| Capability | Current repo status | Risk | Concrete next step |
| --- | --- | --- | --- |
| Components | Partial: 9 fixed `Signal` subtypes, C++ inlined as strings | High | Define a component descriptor: ports, params, state, emitter |
| Modules | Missing | High | Reusable subgraph with namespaced parameter IDs |
| Chains and graphs | Partial: one input, one output, tree-shaped | High | Node and connection IR with topological scheduling |
| Audio ports | Fixed stereo in and out | Medium | Typed port declarations on the IR |
| MIDI, sidechain, automation events | Missing; only `CLAP_EVENT_PARAM_VALUE` is handled | High | Add event port types, then sidechain as a second audio bus |
| Modulation and macros | Parameters can feed expressions; no polarity, curves or macro model | High | Modulation edges with depth, polarity and curve |
| Formula control | Partial: add and multiply only | Medium | Typed expression nodes compiled to C++ |
| Smart value parsing | Missing: `atof` reads `3kHz` as 3, then clamps | Low | Add unit and display metadata to `ParameterDef` |
| Dead-wiring elimination | Partial: unused primitives and includes are omitted | Medium | Reachability pass over ports, plus a host-facing port manifest |
| Codegen | Working for effects; one 686-line string generator | High | Split into lowering passes and an emitter; move DSP into runtime headers |
| Plugin state | Order-dependent, unversioned | Critical | Versioned header and `(id, value)` pairs |
| Plugin GUI | Win32 knobs only | High | Fix thread safety and window class before adding controls |
| VSTBuilder app | Missing: `shared/App.kt` is still the Compose template | High | Start with a read-only graph viewer |
| Round-trip sync | Missing; no serialization format | High | Versioned graph document as source of truth |
| Export View | Missing; export is a Gradle task | Low | Export job model that the CLI and GUI both use |
| Multiband, transport and triggers, analysis modulation | Missing | High | Defer until the IR handles multiple paths |
| Tests and CI | String assertions; CI builds only the wiki | High | Compile generated C++ and run audio and state tests in CI |

## Architectural recommendations

Paths are relative to `kdsp/`, except `build-logic/` and `shared/`.

### Fix these first

- **Shared nodes** (`CppGenerator.emitExpr`, `scan`). Emit each node once into a local variable, in dependency order. `lowpassIndex` and `delayIndex` also merge two separately declared but identical filters because `Signal` is a data class, so give nodes explicit IDs.
- **State** (`state_save`, `state_load`). Write magic, version, count, then `(id, value)` pairs. Ignore unknown IDs, default missing ones, and loop on partial stream reads. Today, adding a parameter also makes old state fail to load.
- **Thread safety** (`params`, `smooth_params`). The Win32 mouse handler and `state_load` write plain floats that `process()` reads. Use atomics or a lock-free queue, and let only the audio thread touch smoothed values. The wiki’s thread-safety claim in `inside-kdsp.md` covers only `ui_dirty`.
- **Window class** (`gui_create`). `KdspPluginGuiClass` is registered against the host’s module handle, so two different kdsp plugins in one DAW would share the first one’s window procedure. Register per DLL with a unique name. This comes from reading Win32 semantics, not a test.
- **Host notification.** GUI edits send no gesture begin or end events and never request a flush, so automation recording and edits while audio is stopped are likely to misbehave.
- **Escaping.** Escape names, IDs, keys and labels before they reach C++, CMake or Inno Setup.

### Core abstractions

Separate three layers. The **graph document** holds what the user wired: modules, stable node IDs, connections. The **IR** is the flattened form with typed ports (audio, note/MIDI, sidechain, control-rate and audio-rate modulation). The **emitter** only prints scheduled IR.

`Signal`, `PluginBuilder` and `plugin { }` can stay as the friendly front end that produces the document. Today a new primitive means editing `Graph.kt`, `Dsl.kt`, validation and `CppGenerator`; a component descriptor puts that in one place.

The cycle check in `collectValidationErrors` cannot currently fire, because immutable `Signal` values cannot form a cycle. Once connections are ID-based it will matter: allow feedback only through an explicit delay node.

### Dead-wiring elimination

Prune in two places, with different rules:

- **Internal DSP:** always remove anything that cannot reach an output, including modulation sources and analysis.
- **Host contract** (parameters, buses, note ports): derive it once, record it in a manifest, and warn when a new version removes something. Removing these can break saved DAW projects.

No MIDI or sidechain port exists yet, so there is nothing to prune for them today. `s_features`, `audio_ports_get` and the two-channel `process()` body are hardcoded and should be generated from the manifest.

### Round-trip and error model

The DSL has one useful property: running it already yields an immutable model, so **code to graph** is practical by executing and serializing. **Graph back into hand-written Kotlin** is the hard part, since variable names, comments, loops and helper functions are lost.

Recommended: a versioned graph file is the source of truth, VSTBuilder generates Kotlin from it into files it owns, and hand-written components live in separate files referenced by ID. Keep canvas layout in the document, keyed by node ID.

Kotlin has no `#error`, so use one diagnostic type (severity, stage, node ID, source location, message) at four boundaries:

1. Kotlin compilation: show compiler messages and keep the last good graph, marked stale.
2. Graph validation: extend `GraphValidationException` from strings to diagnostics.
3. Lowering: unsupported connections, illegal cycles, size limits.
4. Native build: parse compiler output from `KdspBuildTask`.

When stages 1 to 3 fail, the exporter can overwrite `plugin.cpp` with a single `#error` line. That gives you the explicit state you described and stops a stale plugin being built.

### DSP and UX risks

- **Real-time safety:** allocation is confined to `activate`. Add NaN and infinity guards, since one bad sample stays in filter and delay state. `process()` also assumes both buses and two channels exist.
- **Smoothing and CPU:** every parameter uses a fixed 5 ms one-pole, and `KdspLowpass` calls `std::exp` per sample per channel. Make smoothing per-parameter, smooth frequencies logarithmically, and update coefficients at control rate.
- **Delay:** output is wet only, so the Echo example has no dry path. Time is fixed at build time, and `tail_get` always returns 96,000 samples regardless of sample rate or feedback.
- **Multiband:** start with Linkwitz-Riley 4th-order crossovers, with all-pass compensation for three or more bands. Linear phase adds latency that must be reported to the host, including on parallel dry paths.
- **Formulas:** compile them into C++ rather than interpreting them on the audio thread. Guard division and domain errors.
- **Clock and loops:** handle a missing transport, tempo changes mid-block, loop jumps, negative positions and stopped playback. Define a free-running fallback.
- **Modulation:** keep base value and modulation separate, so automation and macros do not overwrite each other. Decide clamp order once.

### Build consistency

- `versions.properties` pins CLAP 1.2.2, while `generateCMakeLists` defaults to 1.2.11.
- Name, ID, version and publisher are declared in both `plugin { }` and `kdsp { }`. The generated C++ hardcodes version 0.1.0 and publisher `kdsp`.
- `KdspCore.kt`, `KdspCodegen.kt` and `kdsp_runtime.hpp` are placeholders.

### Assumptions and unknowns

- I assumed effects come before instruments, and Windows before other platforms, as your wiki roadmap suggests.
- Undecided: whether users must be able to hand-edit generated Kotlin and see it in the GUI. That choice drives the round-trip design.
- Undecided: whether modules are fixed at export time or can be re-patched inside the running plugin. Runtime patching needs a different engine from the current compiler.

## Phased roadmap

### Phase 0: make the current compiler trustworthy

Fix shared nodes, state format, thread safety, window class and escaping. Add CI that compiles generated C++ and checks impulse responses, state reorder and `clap-validator`.

**Done when** the tests above pass and two different kdsp plugins run together in one DAW.

### Phase 1: MVP slice

Introduce the graph document and IR, keeping `plugin { }` working. Build one real module (a filter with drive, used twice in parallel) and a VSTBuilder screen that opens a graph, shows diagnostics, edits parameters and exports.

**Done when** a graph survives save, export and reload without changes.

### Phase 2: core graph and codegen

Add the node editor, typed ports, sidechain and MIDI input, pruning with a port manifest, modules with macros, feedback through delay, and the Export View.

**Done when** an unconnected sidechain or MIDI module produces no matching plumbing in the C++.

### Phase 3: Kilohearts and Patcher power features

1. Macro modulation with polarity and curves, and formula nodes.
2. Series and parallel chains with mix, pan and gain.
3. Envelope followers, velocity, and transport and trigger modes.
4. Multiband sub-host, then dynamic EQ and OTT as reference modules.
5. Spectral features.
