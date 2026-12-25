# kdsp v0.2.1 Implementation Report

## Executive Summary

Version 0.2.1 expands `kdsp` into a feature-complete foundation for advanced audio signal processing and dynamic range control. This release delivers **Sidechain Input routing**, a comprehensive suite of **fundamental DSP components** (Sidechain Compressor, Envelope Follower, Biquad Filter, Fractional Delay), **math signal operations**, and critical **Win32 GUI/audio buffer stability fixes** for DAWs such as FL Studio, Bitwig, Reaper, and Ableton Live.

---

## Key Features & Architecture

### 1. Sidechain Audio Routing (`Signal.Sidechain`)
- **DSL Node**: Introduced `Signal.Sidechain` AST node and `val sidechain: Signal = Signal.Sidechain` in `PluginBuilder`.
- **CLAP Audio Ports**: `CppGenerator` automatically detects sidechain signal references and registers secondary stereo audio input ports (`CLAP_PORT_STEREO` with name `"Sidechain"`).
- **C++ Code Generator**: Generates fallback logic (`float side_l_sample = (side_l != nullptr) ? side_l[i] : in_l_val;`) so plugins function cleanly whether or not a sidechain input is connected in the DAW.

### 2. Fundamental DSP Component Suite
All built-in DSP components adhere to a strict design rule: **components output 100% wet processed signal only**. Dry/wet blending is handled explicitly in user DSL algorithms via `dry.mix(wet, mixAmount)`.

* **`CompressorComponent` (`KdspCompressor`)**:
  - Full-featured dynamic range compressor with optional sidechain detector.
  - Parameters: `thresholdDb` (-40dB to 0dB), `ratio` (1:1 to 20:1), `attackMs`, `releaseMs`, `kneeDb`.
  - Calculates attack/release smoothed envelope and applies soft-knee gain reduction curve in the dB domain.
* **`EnvelopeFollowerComponent` (`KdspEnvelopeFollower`)**:
  - Peak/RMS envelope level detector emitting wet level signals.
* **`BiquadComponent` (`KdspBiquad`)**:
  - 2nd-order Direct Form II Transposed IIR filter with 7 selectable filter types: `Lowpass` (0), `Highpass` (1), `Bandpass` (2), `Notch` (3), `Peak` (4), `LowShelf` (5), and `HighShelf` (6).
* **`FractionalDelayComponent` (`KdspFractionalDelay`)**:
  - Ring buffer delay line with linear sub-sample interpolation for time-modulated effects (chorus, flanger, pitch shifting).

### 3. Math Signal Expressions
- Introduced `Signal.abs()`, `Signal.dbToLin()`, and `Signal.linToDb()` in `SignalScope`.
- C++ codegen generates optimized inline expressions (`std::fabs`, `std::pow(10.0f, x/20.0f)`, `20.0f * std::log10(...)`).

---

## Critical Host & DAW Stability Fixes

### 1. FL Studio Win32 GUI Crash Fix
- **Root Cause**: `CreateWindowExW(...)` dispatches internal window messages (`WM_NCCREATE`, `WM_CREATE`, `WM_PAINT`) *during* window creation before returning. Previously, `SetWindowLongPtrW(..., GWLP_USERDATA, plug)` was called *after* `CreateWindowExW`, causing `GWLP_USERDATA` to be `NULL` (`0x0`) during initial messages and leading to an access violation when reading `plug->params[...]`.
- **Fix**: Passed `plug` as `lpParam` directly into `CreateWindowExW(...)` and handled `WM_NCCREATE` in `kdsp_wnd_proc` to immediately initialize `GWLP_USERDATA`. Added null pointer guards `if (!plug) return DefWindowProcW(...)`.

### 2. Window Class Name Collision Fix
- **Fix**: Replaced static hardcoded window class name `L"KdspPluginGuiClass"` with unique per-plugin class names (`L"${className}GuiClass"`).

### 3. DAW Buffer Null Safety
- **Fix**: Added comprehensive null checking for `proc->audio_outputs`, `data32`, and mono channel configurations in `CppGenerator`.

---

## Verification & Build Summary

- **Gradle Build**: Successful across all subprojects (`:kdsp:core`, `:kdsp:codegen`, `:kdsp:cli`, `:examples:gain`, `:examples:echo`, `:examples:compressor`).
- **Test Suite**: 17 / 17 unit tests passed in `:kdsp:core` and `:kdsp:codegen`.
- **DAW Verification**: `SidechainCompressor` and `Echo` plugins package cleanly into CLAP format.
