# kdsp.core DSL & Graph

`kdsp.core` (`commonMain`, target version `0.1.0-SNAPSHOT`) defines the Kotlin plugin authoring DSL, immutable `Signal` graph, parameter ID hashing engine, and validation rules.

## Defining a Plugin

```kotlin
val graph = plugin(
    id = "com.example.echo",
    name = "Echo",
) {
    // parameters, DSP graph, optional ui { }, and output(...)
}
```

- `id`: Reverse-domain plugin identifier. **Never change this after release**, as DAWs use it to match saved project states.
- `name`: Human-readable display name of the plugin.

## Parameters

```kotlin
val tone = param("tone", 200f..12_000f, default = 4_000f)
```

- Parameter IDs are derived deterministically from the string key via **FNV-1a 32-bit hash** (`parameterIdFromKey(key)`), independent of declaration order.
- Validation enforces non-blank unique keys, finite bounds (`min < max`), and `default in min..max`.

## Signal Operations

| Operation | Signature | Description |
| --- | --- | --- |
| `input` | `val input: Signal` | Stereo audio input signal |
| `const` | `const(value: Float)` | Constant float signal |
| `gain` | `Signal.gain(amount: Signal \| Float)` | Multiplies signal by amount |
| `+` | `Signal + Signal` | Adds two signals |
| `*` | `Signal * (Signal \| Float)` | Multiplies two signals |
| `mix` | `Signal.mix(wet: Signal, amount: Signal \| Float)` | Linear dry/wet crossfade (`0f..1f`) |
| `clip` | `Signal.clip(min: Float = -1f, max: Float = 1f)` | Clamps sample values |
| `lowpass` | `Signal.lowpass(cutoff: Signal \| Float)` | One-pole lowpass filter (Hz) |
| `delay` | `Signal.delay(time: Milliseconds, feedback: Signal \| Float)` | Stereo delay line (`350.ms`) |

## Custom UI (`ui { }`)

```kotlin
ui(width = 320, height = 190) {
    knob(tone, label = "Tone")
    knob(feedback, label = "Feedback")
}
```

Validation verifies positive width/height dimensions and that every `knob` control references a parameter declared in the surrounding `plugin`.
