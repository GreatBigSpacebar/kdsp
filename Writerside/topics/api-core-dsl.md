# kdsp.core DSL & Graph

`kdsp.core` (`commonMain`) defines the plugin DSL, immutable `Signal` graph, and validation rules.

## Defining a Plugin

```kotlin
val graph = plugin(
    id = "com.example.echo",
    name = "Echo",
) {
    // parameters, DSP graph, optional ui { }, and output(...)
}
```

- `id`: Reverse-domain plugin identifier. **Never change this after release**, as DAWs use it to match saved projects.
- `name`: Display name of the plugin.

## Parameters

```kotlin
val tone = param("tone", 200f..12_000f, default = 4_000f)
```

- Parameter IDs are derived deterministically from the string key via **FNV-1a 32-bit hash** (`parameterIdFromKey(key)`), never from declaration order.
- Validation enforces non-blank unique keys, finite bounds (`min < max`), and `default in min..max`.

## Signal Operations

| Operation | Signature | Description |
| --- | --- | --- |
| `input` | `val input: Signal` | Stereo audio input |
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

Validation verifies positive dimensions and that every `knob` references a declared parameter.
