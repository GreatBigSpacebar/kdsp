# Implementation Plan: General-Purpose `Canvas` & Wave Candy–Style `scrollingSpectralHeatmap`

## Goal
Separate `Canvas` (a generic, zero-copy-scrollable pixel-buffer primitive with partial-rect invalidation) from `scrollingSpectralHeatmap` (an audio-driven wrapper that computes 1px spectral slices and drives `Canvas` at a configurable refresh/scroll rate).

---

## Proposed Changes

### 1. `kdsp:ui` ([Layout.kt](file:///c:/projects/kmp/VSTbuilder/kdsp/ui/src/commonMain/kotlin/kdsp/ui/Layout.kt))
- **`LayoutNode.Canvas`**:
  - Add `refreshRateHz: Int = 60` and `scrollSpeedPx: Int = 1` (or `Signal.Param` binding for live speed control).
  - Add `clearColor: UInt = 0xFF1A1C22u`.
- **`LayoutBuilder.scrollingSpectralHeatmap(...)`**:
  - Accept `input: Signal`, `label: String`, `refreshRateHz: Int = 60`, `scrollSpeed: Signal? = null`, `modifier: Modifier = Modifier`.
  - Lower/wrap onto `Canvas` semantics with spectral-slice metadata.

### 2. `kdsp:codegen` ([CppGenerator.kt](file:///c:/projects/kmp/VSTbuilder/kdsp/codegen/src/commonMain/kotlin/kdsp/codegen/CppGenerator.kt))
- **Per-Instance Pixel Buffer (`KdspCanvasBuffer`)**:
  - Allocate `std::vector<uint32_t> pixels` (`width * height`) + `int write_col = 0` + `RECT dirty_rect` on the plugin instance (zero static/global state).
- **Audio → UI Lock-Free Slice Queue**:
  - Audio thread pushes raw mono/stereo samples into a fixed-size lock-free SPSC ring buffer.
- **`WM_TIMER` Partial Invalidation**:
  - Start `SetTimer(hwnd, 1, 1000 / refreshRateHz, nullptr)` in `WM_CREATE` (and `KillTimer` in `WM_DESTROY`).
  - On `WM_TIMER`: compute at most `N` new 1px spectral slices from the SPSC ring buffer, write into `pixels` at `write_col` (advancing `write_col = (write_col + scrollSpeedPx) % width`), and call `InvalidateRect(hwnd, &dirty_rect, FALSE)` so static knobs/labels are **not** repainted.
- **Zero-Copy Circular `StretchDIBits` in `WM_PAINT`**:
  - Blit `[write_col..width)` to the left side and `[0..write_col)` to the right side of `dirty_rect` in two `StretchDIBits` calls.

### 3. `kdsp:preview` ([LayoutPreview.kt](file:///c:/projects/kmp/VSTbuilder/kdsp/preview/src/commonMain/kotlin/kdsp/preview/LayoutPreview.kt))
- Render `Canvas` / `ScrollingSpectralHeatmap` using a Compose `ImageBitmap` / `Canvas` preview.

### 4. `examples/meter` ([Main.kt](file:///c:/projects/kmp/VSTbuilder/examples/meter/src/main/kotlin/examples/meter/Main.kt))
- Add a `speed` parameter knob (`param("speed", 1f..4f, default = 1f)`) and pass `refreshRateHz = 60` to `scrollingSpectralHeatmap`.

---

## Verification Plan
- Run `.\gradlew.bat check` across all modules.
- Run `.\gradlew.bat :examples:meter:kdspPackage` to verify native `.clap`, `.vst3`, and `.exe` compilation.
