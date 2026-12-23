# kdsp MVP technical plan

Roadmap from commit f77ed8d to a minimum viable product · 23 December 2026

## MVP definition

**You can define a module in Kotlin, wire it into a graph, edit that graph in VSTBuilder, export a CLAP and VST3 plugin that contains only the wiring it uses, and reload code edits with clear errors.**

The proof is one reference plugin, a parallel-filter ducker: two instances of a filter module, a mix, and an envelope follower with an optional sidechain that turns the gain down.

| In the MVP | After the MVP |
| --- | --- |
| Stereo effects with an optional sidechain | Instruments, MIDI input, note events |
| Modules, series and parallel routing, mix, gain, pan | Multiband sub-host, OTT, dynamic EQ |
| Envelope follower as a control signal | Macros, curves, formulas, spectral analysis |
| Smart values such as `3kHz` | Transport, triggers, loop modes |
| Basic node canvas, inspector, diagnostics, Export View | Custom plugin UI designer |
| Windows x64, CLAP and VST3, current standalone and installer | macOS, Linux, code signing |

This pulls sidechain and pruning forward from the review’s Phase 2, because without them the MVP would not prove your main idea.

## Principles and how they are enforced

| Principle | Enforcement |
| --- | --- |
| Fluent but explicit | Named typed ports and explicit connections; no hidden routing |
| Unused wiring is not emitted | A pruning pass, with tests asserting what is absent from the C++ |
| Real-time safety | No allocation, locks or I/O in `process()`; one thread owns DSP state |
| Deterministic output | Stable ordering; the same graph gives byte-identical files |
| Invalid input never fails silently | One diagnostic model; stale or partial output is never built |
| Saved projects keep working | Stable IDs, versioned state, recorded port manifest |
| Small pure core | No GUI or platform code in `kdsp/core`; no JVM in the plugin |

## Target architecture

```
Kotlin DSL ─┐
            ├─> GraphDocument -> validate -> flatten -> prune
VSTBuilder ─┘        -> manifest -> schedule -> emit C++ -> CMake
```

| Location | Responsibility |
| --- | --- |
| `kdsp/core` | Document, ports, component specs, DSL, validation, diagnostics |
| `kdsp/codegen` | Lowering passes, C++ and CMake emitters, Kotlin emitter |
| `kdsp/runtime` | Real DSP headers, parameter smoothing, state, CLAP glue |
| `shared`, `desktopApp` | VSTBuilder editor, diagnostics, Export View |
| `build-logic/kdsp-gradle` | Describe, export, build and package tasks |

## Technical design

### Document and ports

```kotlin
enum class PortType { AUDIO, CONTROL, NOTE }   // NOTE is reserved

data class PortSpec(val id: String, val type: PortType,
                    val optional: Boolean = false, val normalledTo: String? = null)
data class Node(val id: String, val type: String, val values: Map<String, Float>)
data class Connection(val from: PortRef, val to: PortRef)
data class GraphDocument(val schema: Int, val plugin: PluginMeta, val nodes: List<Node>,
    val connections: List<Connection>, val exposed: List<ExposedParam>,
    val layout: Map<String, Point>)
```

Store it as JSON with `kotlinx.serialization`. A sidechain is an audio input with a sidechain role. `normalledTo` says what an unconnected input receives: the ducker’s detector listens to the main input when no sidechain is wired.

### DSL

Keep `plugin { }`, and have it produce a document. The shape to aim for:

```kotlin
val Ducker = module("ducker") {
    val audio = audioIn("in")
    val key = sidechainIn("key", normalledTo = audio)
    val amount = param("amount", 0f..1f, default = 0.5f)
    val env = envelope("env", key)
    audioOut("out", vca("vca", audio, gain = 1f - env * amount))
}
```

Every node takes an explicit ID. An exposed parameter’s key is `instanceId/paramKey`, hashed with the existing `parameterIdFromKey`. Display names can change; IDs cannot. Existing flat keys stay as they are.

### Compiler passes

1. **Validate:** types, missing required inputs, duplicate IDs, cycles. Feedback needs an explicit delay node.
2. **Flatten:** expand modules, prefixing node IDs with the instance ID.
3. **Prune:** walk backwards from the outputs. A normalled input resolves to its source before the walk.
4. **Manifest:** derive parameters and buses from what survives. An unused sidechain produces no second bus.
5. **Schedule:** topological order, ties broken by node ID.
6. **Emit:** each node computed once into a local variable; include only the runtime headers used.

Replace the `Signal` recursion in `CppGenerator` with these passes. This fixes the reused-filter bug and the exponential source growth.

### Runtime and state

Move the C++ primitives out of Kotlin strings into headers that can be tested alone. GUI and host changes reach the audio thread through atomics or a fixed-size queue. State becomes magic, schema version, count, then `(id, value)` pairs. If you have already shipped plugins, also read the old headerless format.

### Code round-trip

The graph file is the source of truth and VSTBuilder generates `Patch.kt` from it. To reload an edited file:

1. A new `kdspDescribe` Gradle task compiles and runs it, writing the document and diagnostics as JSON.
2. On failure, the canvas keeps the last good graph, marked stale, export is disabled, and `plugin.cpp` is replaced with an `#error` line.
3. On success, the GUI imports the graph and keeps layout by node ID.
4. If regenerating Kotlin from the import would lose hand-written code (comments, loops, helpers), the graph opens read-only until you choose to overwrite.

This executes the user’s code, which is fine for your own projects. Do not open untrusted ones.

### VSTBuilder

Replace the template in `shared/App.kt` with a canvas (add, delete, connect), an inspector, a diagnostics list that selects the faulty node, and an Export View (formats, output folder, build log). Keep editor state in a plain Kotlin class with commands, so undo and tests do not depend on Compose.

## Roadmap

Sizes are relative: S, M or L. Each milestone ends at its exit test.

| Milestone | Work | Size | Exit test |
| --- | --- | --- | --- |
| M0 Safety net | CI on Windows; compile generated C++; host harness for audio and state; sidechain spike through `clap-wrapper` | M | CI fails on the known bugs; VST3 sidechain works in FL Studio |
| M1 Correctness | Shared-node fix, versioned state, thread safety, unique window class, escaping, one source for versions | M | Review tests pass; two kdsp plugins run together |
| M2 Document | Ports, nodes, serialization, diagnostics, DSL front end | L | Gain and Echo round-trip through JSON and sound unchanged |
| M3 Compiler | Passes, runtime headers, modules, sidechain, envelope follower | L | Ducker builds with and without sidechain; the unused version has one input bus |
| M4 Round-trip | Kotlin emitter, `kdspDescribe`, reload and overwrite rules | M | Document to Kotlin to document is identical; a broken edit blocks export |
| M5 VSTBuilder | Viewer first, then editing, diagnostics, Export View | L | Ducker can be wired and exported without editing files |
| M6 Release check | `clap-validator`, `pluginval`, DAW reload tests, docs | S | All acceptance criteria below pass |

Order: M0, M1, M2, M3, then M4 and M5. The read-only viewer can start once M2 is done. The M1 fix for shared nodes can be small, since M3 replaces that code.

### First tasks

1. Add a test that loads state across reordered parameters and watch it fail.
2. Add an audio test for `f + f` and watch it fail.
3. Write a hand-coded CLAP sidechain plugin, wrap it as VST3 and try it in FL Studio.
4. Fix the state format.
5. Emit shared nodes once.

## MVP acceptance criteria

- The ducker is built from reusable modules in both the DSL and the GUI.
- Disconnecting the sidechain removes its bus and plumbing from the generated plugin.
- No MIDI code or note port is emitted.
- Saving in a DAW, adding or reordering a parameter, and reloading keeps existing values.
- Exporting the same graph twice gives identical source.
- Every invalid case in the test set shows a located diagnostic and produces no binary.
- Both validators pass, and audio tests show no NaN, infinity or allocation in `process()`.

## Risks and decisions

| Risk | Response |
| --- | --- |
| VST3 sidechain through the wrapper misbehaves | Spike in M0, before the port design is fixed |
| Hand-edited Kotlin is richer than the graph | Read-only rule; never overwrite without asking |
| Canvas work grows without limit | Viewer first; no grouping, minimap or theming |
| Removing a bus breaks saved DAW projects | Compare manifests between exports and warn |

Three choices are assumed here. Change them before M2 if they are wrong:

- The graph file, not Kotlin, is the source of truth.
- Graphs are fixed at export; no re-patching inside the running plugin.
- Sidechain proves pruning; MIDI input follows the MVP.
