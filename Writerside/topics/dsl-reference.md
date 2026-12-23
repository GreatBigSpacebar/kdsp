# `kdsp` DSL Reference

Exact syntax, signatures, types, validation rules, and versioning for the `kdsp` Kotlin DSL (`kdsp.core`, target version `0.1.0-SNAPSHOT`).

---

## 1. Lexical & Grammar Overview

- **Host language:** Kotlin (`.kt` files, JVM / KMP `commonMain`).
- **Entry point:** `kdsp.core.plugin(id, name, block)`
- **Scoping:** Kotlin receiver lambdas (`PluginBuilder.() -> Unit` and `UiBuilder.() -> Unit`).
- **Comments & literals:** Standard Kotlin comments (`//`, `/* ... */`), `String` literals, `Float` literals (`0f`, `0.35f`), `ClosedFloatingPointRange<Float>` (`0f..2f`), and `Int.ms` / `Float.ms` (`350.ms`).

### Semi-Formal Grammar

```ebnf
Plugin      := "plugin(" "id" "=" String "," "name" "=" String ")" "{" Statement* "}"
Statement   := ParamDecl | OutputStmt | UiBlock
ParamDecl   := "val" Ident "=" "param(" String "," FloatRange "," "default" "=" Float ")"
OutputStmt  := "output(" SignalExpr ")"
UiBlock     := "ui(" ["width" "=" Int ","] ["height" "=" Int] ")" "{" KnobStmt* "}"
KnobStmt    := "knob(" Ident ["," "label" "=" String] ")"

SignalExpr  := "input"
             | Ident
             | "const(" Float ")"
             | SignalExpr ".gain(" (SignalExpr | Float) ")"
             | SignalExpr "+" SignalExpr
             | SignalExpr "*" (SignalExpr | Float)
             | SignalExpr ".mix(" SignalExpr "," (SignalExpr | Float) ")"
             | SignalExpr ".clip(" ["min" "=" Float ","] ["max" "=" Float] ")"
             | SignalExpr ".lowpass(" (SignalExpr | Float) ")"
             | SignalExpr ".delay(" "time" "=" Millis "," "feedback" "=" (SignalExpr | Float) ")"
```

---

## 2. Construct & Block Reference

### `plugin`

| Attribute | Type | Required | Default | Constraints |
| --- | --- | --- | --- | --- |
| `id` | `String` | Yes | — | Non-blank; immutable after release |
| `name` | `String` | Yes | — | Non-blank |
| `block` | `PluginBuilder.() -> Unit` | Yes | — | Must call `output(...)` |

- **Signature:** `fun plugin(id: String, name: String, block: PluginBuilder.() -> Unit): PluginGraph`
- **Returns:** Validated `PluginGraph`. Throws `GraphValidationException` on any validation error.
- **Nesting:** Top-level entry point. Cardinality: 1 per plugin.

```kotlin
val graph = plugin(id = "com.example.gain", name = "Gain") {
    val g = param("gain", 0f..2f, default = 1f)
    output(input.gain(g))
}
```

### `param`

| Attribute | Type | Required | Default | Constraints |
| --- | --- | --- | --- | --- |
| `key` | `String` | Yes | — | Non-blank, unique within `plugin` |
| `range` | `ClosedFloatingPointRange<Float>` | Yes | — | Finite; `range.start < range.endInclusive` |
| `default` | `Float` | Yes | — | Finite; `default in range` |

- **Signature:** `fun param(key: String, range: ClosedFloatingPointRange<Float>, default: Float): Signal.Param`
- **Side effects:** Registers `ParameterDef` with deterministic FNV-1a `id = parameterIdFromKey(key)`.
- **Nesting:** Direct child of `PluginBuilder`. Cardinality: 0..N.

```kotlin
val tone = param("tone", 200f..12_000f, default = 4_000f)
```

### `output`

| Attribute | Type | Required | Default | Constraints |
| --- | --- | --- | --- | --- |
| `signal` | `Signal` | Yes | — | Must be acyclic; all `Param` keys must be declared |

- **Signature:** `fun output(signal: Signal)`
- **Side effects:** Sets `PluginGraph.output` (last call wins if called multiple times).
- **Nesting:** Direct child of `PluginBuilder`. Cardinality: exactly 1 required.

```kotlin
output(input.gain(0.5f))
```

### `ui`

| Attribute | Type | Required | Default | Constraints |
| --- | --- | --- | --- | --- |
| `width` | `Int` | No | `360` | `> 0` |
| `height` | `Int` | No | `200` | `> 0` |
| `block` | `UiBuilder.() -> Unit` | Yes | — | — |

- **Signature:** `fun ui(width: Int = 360, height: Int = 200, block: UiBuilder.() -> Unit)`
- **Side effects:** Sets `PluginGraph.ui`.
- **Nesting:** Direct child of `PluginBuilder`. Cardinality: 0..1.

```kotlin
ui(width = 320, height = 190) {
    knob(tone, "Tone")
}
```

### `knob`

| Attribute | Type | Required | Default | Constraints |
| --- | --- | --- | --- | --- |
| `param` | `Signal.Param` | Yes | — | `param.key` must be declared in parent `plugin` |
| `label` | `String` | No | `param.key` | — |

- **Signature:** `fun knob(param: Signal.Param, label: String = param.key)`
- **Nesting:** Direct child of `UiBuilder`. Cardinality: 0..N.

```kotlin
knob(feedback, label = "Feedback")
```

---

## 3. Built-in Types, Operators & Functions

### Core Types

- `Signal` (sealed interface): `Input`, `Param(key)`, `Const(value)`, `Add(left, right)`, `Multiply(left, right)`, `Gain(input, amount)`, `Mix(dry, wet, amount)`, `Clip(input, min, max)`, `Lowpass(input, cutoff)`, `Delay(input, timeMs, feedback)`.
- `Milliseconds(val value: Float)`: Created via `Int.ms` or `Float.ms` (e.g., `350.ms`).
- `ParameterDef(key, min, max, default, id: UInt)`.
- `PluginGraph(id, name, parameters, output, ui)`.

### Signal Operators & Extensions

| Member | Signature | Notes |
| --- | --- | --- |
| `input` | `val input: Signal` | Stereo audio input |
| `const` | `fun const(value: Float): Signal.Const` | `value` must be finite |
| `gain` | `fun Signal.gain(amount: Signal \| Float): Signal` | Multiplies signal by `amount` |
| `+` | `operator fun Signal.plus(other: Signal): Signal` | Standard Kotlin `+` precedence |
| `*` | `operator fun Signal.times(other: Signal \| Float): Signal` | Standard Kotlin `*` precedence |
| `mix` | `fun Signal.mix(wet: Signal, amount: Signal \| Float): Signal` | Linear crossfade `dry + (wet - dry) * amount` |
| `clip` | `fun Signal.clip(min: Float = -1f, max: Float = 1f): Signal` | `min < max`, both finite |
| `lowpass` | `fun Signal.lowpass(cutoff: Signal \| Float): Signal` | One-pole lowpass (Hz) |
| `delay` | `fun Signal.delay(time: Milliseconds, feedback: Signal \| Float): Signal` | `time.value > 0f` and finite |

---

## 4. Validation, Diagnostics & Error Codes

All validation runs eagerly inside `plugin(...)` via `PluginGraph.validate()`. On failure, `GraphValidationException(val errors: List<String>)` is thrown.

| Trigger | Error Message Pattern |
| --- | --- |
| Blank `id` | `Plugin id must not be blank.` |
| Blank `name` | `Plugin name must not be blank.` |
| Blank `param` key | `Parameter key must not be blank.` |
| Duplicate `param` key | `Duplicate parameter key: '<key>'.` |
| FNV-1a hash collision | `Parameter ID hash collision between '<k1>' and '<k2>'.` |
| `NaN` / `Infinity` in `param` | `Parameter '<key>' must have finite min, max, and default values.` |
| `min >= max` in `param` | `Parameter '<key>' min (<min>) must be less than max (<max>).` |
| `default` out of range | `Parameter '<key>' default (<default>) must be within <min>..<max>.` |
| Missing `output(...)` | `Plugin must declare an output(...).` |
| `NaN` / `Infinity` in `const` | `Constant signal value must be finite (got <value>).` |
| Undeclared `Signal.Param` | `Unknown parameter reference: '<key>'.` |
| Invalid `clip` range | `Clip range must be finite with min < max (got <min>..<max>).` |
| Invalid `delay` time | `Delay timeMs must be finite and > 0 (got <timeMs>).` |
| Non-positive `ui` size | `UI dimensions must be positive (got <w>x<h>).` |
| Unknown `knob` param | `UI control references unknown parameter: '<key>'.` |

---

## 5. Deprecation & Versioning Matrix

| Construct / API | Status | Version | Notes |
| --- | --- | --- | --- |
| `kdsp.core` DSL (`plugin`, `param`, `output`, `ui`) | Active Target | `0.1.0-SNAPSHOT` | Core DSL framework |
| `Milliseconds` (`value class` without `@JvmInline`) | Removed | `0.1.0-SNAPSHOT` | Replaced with `data class Milliseconds` for KMP JVM compatibility |
