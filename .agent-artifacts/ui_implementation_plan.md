# Native Resizable UI Sprint Implementation Plan

This plan details making `kdsp` generated Win32 plugin UIs natively resizable by the DAW host, while maintaining 100% backward compatibility with the existing Kotlin DSL API (`ui(width = 360, height = 200) { knob(...) }`).

## User Review Required

> [!NOTE]
> **DSL Compatibility**: The Kotlin DSL API `ui(width = 360, height = 200) { knob(...) }` remains unchanged. The `width` and `height` parameters define the **base design resolution / aspect ratio**, and all UI controls (knobs, labels, values, hit-testing) will scale dynamically up or down when resized by the host DAW.

## Proposed Changes

---

### Codegen Module (`kdsp:codegen`)

#### [MODIFY] [CppGenerator.kt](file:///C:/projects/kmp/VSTbuilder/kdsp/codegen/src/commonMain/kotlin/kdsp/codegen/CppGenerator.kt)
- **CLAP GUI Resizability**:
  - `gui_can_resize`: return `true`.
  - `gui_get_resize_hints`: set `can_resize_horizontally = true`, `can_resize_vertically = true`, `min_width = 180`, `min_height = 100`.
  - `gui_get_size`: return current window dimensions.
  - `gui_adjust_size`: clamp width/height to valid bounds (min 180x100, max 3840x2160).
  - `gui_set_size`: call `SetWindowPos(hwnd, nullptr, 0, 0, w, h, SWP_NOMOVE | SWP_NOZORDER | SWP_NOACTIVATE)` and trigger window redraw.
- **Win32 Window Message Loop (`kdsp_wnd_proc`)**:
  - Handle `WM_SIZE` to invalidate rect and redraw instantly during host window dragging.
  - Update `WM_PAINT` to compute scale factors:
    $$\text{scale\_x} = \frac{\text{client\_width}}{\text{base\_width}}, \quad \text{scale\_y} = \frac{\text{client\_height}}{\text{base\_height}}$$
    $$\text{scale} = \min(\text{scale\_x}, \text{scale\_y})$$
  - Scale title font/position, knob center coordinates, outer ring radius, pointer length, text font height, and label bounds proportionally.
  - Update `WM_LBUTTONDOWN` and `WM_MOUSEMOVE` to scale hit-testing regions and drag sensitivity according to current window dimensions.

---

### Tests

#### [MODIFY] [CppGeneratorTest.kt](file:///C:/projects/kmp/VSTbuilder/kdsp/codegen/src/commonTest/kotlin/kdsp/codegen/CppGeneratorTest.kt)
- Add test verifying that generated C++ code includes `gui_can_resize` returning `true`, `gui_get_resize_hints` with scaling flags, and `WM_SIZE` message handling.

---

## Verification Plan

### Automated Tests
- Run Gradle unit tests:
  ```bash
  ./gradlew :kdsp:codegen:check
  ```
- Build all example plugins:
  ```bash
  ./gradlew :examples:echo:build :examples:compressor:build
  ```

### Manual Verification
- Verify generated C++ plugin code in `build/kdsp/src/plugin.cpp` contains dynamic scaling and CLAP resize callbacks.
