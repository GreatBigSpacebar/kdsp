# `kdsp-ui` Architecture & Technical Design Specification

> **Status:** Draft Architecture Specification  
> **Scope:** Dedicated internal UI framework (`kdsp-ui`) for `kdsp`, lowering a Compose-inspired Kotlin DSL into zero-GC, multi-instance-safe C++17 for VST3 and CLAP plugin targets.

---

## 1. Strategic Context & Hard Constraints

### 1.1 Authoring Experience
`kdsp-ui` provides a declarative, Compose-like Kotlin DSL housed inside a scoped `ui { ... }` entry point:
- **Receiver Isolation:** Bounded by `@KdspUiDsl` (`@DslMarker`) so DSP graph builders (`ModuleBuilder`, `SignalScope`) and host builders (`PluginBuilder`) cannot leak into UI component trees, and vice versa.
- **Compose Semantics:** Faithful emulation of Compose's single-pass measurement/layout model (`Constraints`, `MeasurePolicy`, `Arrangement`, `Alignment`), ordered `Modifier` chains, slot APIs (`@Composable`-style trailing lambdas), and `CompositionLocal`-style ambient theme/context injection (`LocalTheme`, `LocalDensity`, `LocalParamAccessor`).
- **Zero Hand-Written C++:** Plugin authors write 100% Kotlin. All C++ editor structs, layout/draw descriptors, parameter/telemetry binding tables, and Win32/macOS/Linux host view glue are emitted by `kdsp-ui-codegen-cpp`.

### 1.2 Shipped Target Constraints
- **Zero JVM / GC Runtime:** Generated C++17 compiles directly into **VST3** and **CLAP** shared libraries (`Echo.clap`, `Echo.vst3`, etc.) with no embedded JVM, no garbage collector, and no dynamic reflection.
- **Strict Multi-Instance Isolation:** Zero mutable `static` or global UI state. Every plugin instance owns an isolated `KdspUiInstance` allocated on editor open and deterministically destroyed on editor close (`gui_destroy` / `IPlugView::removed`).
- **Real-Time Audio-Thread Isolation:** The audio `process()` callback never touches the UI tree, never acquires UI mutexes, and never allocates. Parameter changes and telemetry (meters, oscilloscopes, spectra) cross the audio↔UI boundary exclusively via lock-free SPSC/atomic ring buffers and atomic dirty flags.

---

## 2. Module Boundaries & Repository Architecture

### 2.1 Sub-Module Split

```
kdsp/
├── kdsp:core                  # Existing DSP graph, ParameterDef, KdspFeature, DspComponent
├── kdsp:codegen               # Existing C++17 DSP + CLAP/VST3 host codegen
├── kdsp-ui:dsl                # Public authoring DSL: @KdspUiDsl, Layout, Modifier, Theme, Components
├── kdsp-ui:ir                 # Serializable UI IR schema, SlotTable, deterministic IDs, validation
├── kdsp-ui:codegen-cpp        # Lowering UI IR -> C++17 structs, binding tables, layout/draw trees
├── kdsp-ui:runtime-cpp        # Header-only / static C++17 runtime (layout engine, Skia/GDI/D2D backend, input)
└── kdsp-ui:preview            # [Optional] Desktop JVM preview host using Skiko/Compose for rapid iteration
```

### 2.2 Dependency Direction Rules

```mermaid
flowchart LR
    DSL["kdsp-ui:dsl"] --> IR["kdsp-ui:ir"]
    Core["kdsp:core"] --> IR
    IR --> CodegenUI["kdsp-ui:codegen-cpp"]
    CodegenDSP["kdsp:codegen"] --> CodegenUI
    CodegenUI --> RuntimeCPP["kdsp-ui:runtime-cpp"]
```

- **`kdsp-ui:dsl` → `kdsp-ui:ir`:** DSL builders emit `UiNode`s into `UiIrBuilder`. `kdsp-ui:dsl` has **zero** dependency on `kdsp:codegen` or C++ details.
- **`kdsp:core` → `kdsp-ui:ir`:** `UiSpec` (or `UiIrGraph`) is referenced by `PluginGraph` without `kdsp:core` depending on `kdsp-ui:dsl` internals.
- **`kdsp:codegen` ↔ `kdsp-ui:codegen-cpp`:** `kdsp:codegen` invokes `KdspUiCppGenerator.emitEditor(uiIr, paramTable)` when `PluginGraph.ui != null`.
- **Public API vs. Internal SPI:**
  - **Public API:** `kdsp-ui:dsl` (`ui { }`, `Row`, `Column`, `Box`, `Modifier`, `Theme`, `Knob`, `Slider`, `Meter`, etc.).
  - **Internal SPI:** `kdsp-ui:ir` (`UiNode`, `ModifierOp`, `SlotDescriptor`, `BindingRef`) and `kdsp-ui:codegen-cpp` (`UiBackendEmitter`).
  - **Versioning Policy:** Prefer `@Deprecated` over deletion for public DSL symbols; IR schema carries an explicit `schemaVersion: Int` for forward-compatible tooling.

### 2.3 Binding to `kdsp` Parameters & Telemetry
- **Parameters:** `ui { ... }` receives a `UiScope` bound to `PluginGraph.parameters`. Components bind to `ParamRef(key, id)`—never raw `float*` pointers or `clap_plugin_t*` handles.
- **Telemetry Streams:** DSP nodes can declare named `TelemetrySource`s (e.g., `PeakMeter`, `OscilloscopeBuffer`, `FftSpectrum`) which `kdsp:codegen` lowers to lock-free SPSC ring buffers / atomic peak holders. UI components bind to `TelemetryRef(key)` by name.

---

## 3. Authoring DSL Specification (`kdsp-ui:dsl`)

### 3.1 Root Entry Point & `@DslMarker` Isolation

```kotlin
@DslMarker
annotation class KdspUiDsl

@KdspUiDsl
interface UiScope {
    val theme: KdspTheme
    fun <T> remember(key: Any? = null, init: () -> T): StateSlot<T>
}
```

Inside `PluginBuilder`:
```kotlin
ui(width = 480, height = 260, resizable = true) {
    CompositionLocalProvider(LocalTheme provides DarkStudioTheme) {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Knob(param = tone, label = "Tone")
            Meter(telemetry = "output_peak", modifier = Modifier.width(24.dp).fillMaxHeight())
        }
    }
}
```

### 3.2 Layout Primitives & Constraint Semantics
- **`Constraints`:** `(minWidth: Int, maxWidth: Int, minHeight: Int, maxHeight: Int)` in logical `dp` (scaled by host DPI / window resize factor at runtime).
- **Primitives:**
  - `Row(modifier, horizontalArrangement, verticalAlignment, content)`
  - `Column(modifier, verticalArrangement, horizontalAlignment, content)`
  - `Box(modifier, contentAlignment, propagateMinConstraints, content)`
  - `Spacer(modifier)`
  - `Layout(modifier, measurePolicy, content)` for custom single-pass measure/place policies.
- **Intrinsic Measurement:** `minIntrinsicWidth`, `maxIntrinsicWidth`, `minIntrinsicHeight`, `maxIntrinsicHeight` supported on `Row`/`Column`/`Box` for `IntrinsicSize.Min` / `IntrinsicSize.Max` without exponential re-measurement.

### 3.3 Ordered `Modifier` Chain Semantics
Modifiers are immutable linked/list nodes evaluated **outer-to-inner** for layout/drawing and **inner-to-outer** for input:
1. **Layout & Sizing:** `padding(...)`, `size(...)`, `width(...)`, `height(...)`, `fillMaxSize()`, `weight(f)`, `align(...)`.
2. **Visuals:** `background(color, shape)`, `border(width, color, shape)`, `clip(shape)`, `alpha(f)`.
3. **Pointer & Input:** `pointerInput(onDown, onDrag, onUp, onWheel)` (lowered to structured gesture descriptors, not arbitrary lambdas).
4. **Custom Draw:** `drawBehind { ... }` / `Canvas { ... }` using a bounded `DrawScope` (`drawCircle`, `drawArc`, `drawLine`, `drawRect`, `drawPath`, `drawText`).
5. **Semantics:** `semantics { contentDescription = ...; role = ... }`.

### 3.4 Custom Reusable Components
Authors compose primitives + typed state slots + parameter/telemetry bindings:
- **Stateless/Bound:** `Knob(param: Signal.Param, label: String, modifier: Modifier = Modifier)`
- **Local UI State:** `val isHovered = remember { false }` (lowered to a typed slot in the instance's `SlotTable`).
- **Telemetry:** `Meter`, `Oscilloscope`, `Spectrum` bind to `TelemetryRef` and read from the lock-free ring buffer on `WM_PAINT` / `vsync` tick.

### 3.5 Forbidden Constructs & Enforcement
Because `ui { ... }` lowers to static C++17:
- **Forbidden:**
  - Arbitrary unlowerable Kotlin closures capturing mutable host state or performing I/O / reflection / coroutines.
  - Unbounded dynamic collections (`mutableListOf()` growing per frame) inside `DrawScope` or `Modifier`.
  - Blocking calls (`Thread.sleep`, mutexes) or raw host handles (`HWND`, `clap_window_t`).
- **Enforcement Strategy:**
  - **Compile-time:** `@KdspUiDsl` receiver isolation + closed `DrawScope` / `PointerScope` APIs.
  - **IR Validation:** `UiIrValidator` rejects unsupported node/modifier combinations, unknown `ParamRef` / `TelemetryRef` keys, and cycles before C++ emission.

---

## 4. UI Intermediate Representation & Lowering (`kdsp-ui:ir`)

### 4.1 Canonical Serializable UI IR Schema

```kotlin
@Serializable
data class UiIrGraph(
    val schemaVersion: Int = 1,
    val baseWidth: Int,
    val baseHeight: Int,
    val resizable: Boolean = true,
    val root: UiNode,
    val slotTable: List<SlotDescriptor>,
    val paramBindings: List<ParamBinding>,
    val telemetryBindings: List<TelemetryBinding>,
)
```

- **Deterministic IDs:** Every `UiNode` receives a stable `nodeId: UInt` derived from its structural path + key (FNV-1a), enabling deterministic C++ member naming (`ui_node_0`, `slot_0`) and incremental diffing in `kdsp-ui:preview`.
- **Modifier Chains:** Lowered to `List<ModifierOp>` (`PaddingOp`, `SizeOp`, `WeightOp`, `BackgroundOp`, `BorderOp`, `PointerOp`, `DrawOp`).
- **Constraints, Arrangement, Alignment:** Represented as flat value enums/structs (`ArrangementSpec`, `AlignmentSpec`, `ConstraintsSpec`).

### 4.2 Typed State Slot Table
- Bounded local UI state (`Boolean`, `Int`, `Float`, `Color`, `Offset`) is allocated in a flat `SlotDescriptor` table at compile time.
- Conditional branches (`if (cond) { ... } else { ... }`) are lowered to `ConditionalNode(conditionExpr, trueBranch, falseBranch)` with pre-allocated slot ranges so **zero** heap allocations occur when toggling UI state at runtime.
- `[TODO: verify]` Maximum nesting depth and static slot-table size limits for complex multi-tab plugin UIs.

---

## 5. C++ Codegen & Runtime (`kdsp-ui:codegen-cpp` & `kdsp-ui:runtime-cpp`)

- **Codegen:** `kdsp-ui:codegen-cpp` emits:
  1. `KdspUiState` struct containing the flat `SlotTable` values and `ParamBinding` / `TelemetryBinding` indices.
  2. Static `constexpr` layout & modifier descriptor arrays.
  3. `on_paint(HDC / ID2D1RenderTarget*)` and `on_pointer(...)` dispatchers.
- **Runtime:** `kdsp-ui:runtime-cpp` provides the single-pass `measure()` / `layout()` engine, DPI scaling, and platform backends (Win32 GDI/Direct2D, with macOS CoreGraphics/Metal and Linux X11/Cairo planned).
- `[TODO: benchmark]` Measure GDI vs. Direct2D frame time at 60fps with 32+ animated knobs and a 1024-point oscilloscope.
