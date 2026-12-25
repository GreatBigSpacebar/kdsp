# `kdsp` DSL Guide

Learn how to design, compose, debug, and evolve audio plugins using the `kdsp` Kotlin DSL (version `0.2.0-SNAPSHOT`). For exact signatures and validation rules, see the [DSL Reference](dsl-reference.md).

---

## 1. Mental Model & Quick Start

A `kdsp` script does **not** run audio processing on the JVM. Instead, it constructs an immutable **DSP graph** (`PluginGraph`) that `CppGenerator` compiles into native C++17:

- `input` represents the stereo audio stream.
- `param(...)` declares an automatable DAW parameter (smoothed over 5ms in C++).
- `output(...)` defines the final stereo signal expression.

### Hello World (Stereo Gain)

```kotlin
package com.example.gain

import kdsp.codegen.CppGenerator
import kdsp.core.plugin
import java.io.File

fun main(args: Array<String>) {
    val graph = plugin(id = "com.example.gain", name = "Gain") {
        val gain = param("gain", 0f..2f, default = 1f)
        output(input.gain(gain))
    }

    val outDir = File(args.firstOrNull() ?: "build/kdsp/src")
    outDir.mkdirs()
    File(outDir, "plugin.cpp").writeText(CppGenerator.generatePluginCpp(graph))
    File(outDir, "CMakeLists.txt").writeText(CppGenerator.generateCMakeLists(graph))
}
```

Run `kdsp build` to compile `.clap`, `.vst3`, and `.exe` binaries.

---

## 2. Progressive Walkthrough

### Step 1: Chaining DSP Nodes

Signals are immutable values, so you can chain operations fluently:

```kotlin
val tone = param("tone", 200f..12_000f, default = 4_000f)
val feedback = param("feedback", 0f..0.9f, default = 0.35f)

val wet = input
    .lowpass(cutoff = tone)
    .delay(time = 350.ms, feedback = feedback)
```

### Step 2: Blending Dry & Wet Signals

Use `.mix(wet, amount)` to crossfade between the original `input` and the processed `wet` signal:

```kotlin
val mix = param("mix", 0f..1f, default = 0.5f)
output(input.mix(wet, amount = mix).clip(-1f, 1f))
```

### Step 3: Adding a Custom Win32 UI

Add an optional `ui { }` block so both CLAP and VST3 hosts (including FL Studio) display interactive knobs:

```kotlin
ui(width = 360, height = 190) {
    knob(tone, "Tone")
    knob(feedback, "Feedback")
    knob(mix, "Mix")
}
```

---

## 3. Idiomatic Patterns & Recipes

### Reusable Kotlin Helper Functions

Because `kdsp` is standard Kotlin, you can extract reusable DSP building blocks as extension functions on `Signal`:

```kotlin
fun Signal.warmEcho(cutoff: Signal, feedback: Signal): Signal =
    this.lowpass(cutoff)
        .delay(time = 350.ms, feedback = feedback)
        .clip(-1f, 1f)
```

**Why this is preferred:** Helper functions keep `plugin { ... }` readable and let you unit-test graph construction without duplicating C++ code.

---

## 4. Anti-Patterns & Gotchas

> [!WARNING]
> **Never rename `id` or `param` keys after releasing a plugin.**
> Parameter IDs are hashed from the string key (see [param](dsl-reference.md#param)). Renaming `"tone"` to `"cutoff"` breaks saved DAW automation and presets.

- **Calling `output(...)` twice:** The second call silently overwrites the first. Keep a single `output(...)` at the end of `plugin { ... }`.
- **Reordering `param(...)` declarations:** Safe for DAW project compatibility (IDs come from keys, not order), but avoid changing `min`/`max` ranges after release.

---

## 5. Debugging & Refactoring

1. **Inspect generated C++:** Run `.\gradlew.bat kdspExport` and open `build/kdsp/src/plugin.cpp` to verify the exact DSP expression and parameter table emitted.
2. **Catch graph errors fast:** `plugin(...)` validates immediately on the JVM, so running `kdspExport` (or a unit test) reports all `GraphValidationException` issues in seconds without invoking CMake or MSVC.
3. **Evolving a plugin:** Add new `param(...)` keys freely; keep existing keys and `plugin(id = ...)` stable.
