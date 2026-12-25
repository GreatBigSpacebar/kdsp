# kdsp.codegen C++ Generator

`kdsp.codegen` (`commonMain`, target version `0.2.0-SNAPSHOT`) translates a validated `PluginGraph` into self-contained C++17 source code (`plugin.cpp`) and a CMake build definition (`CMakeLists.txt`).

## `CppGenerator` API

```kotlin
val cpp: String = CppGenerator.generatePluginCpp(graph)
val cmake: String = CppGenerator.generateCMakeLists(
    graph = graph,
    clapVersion = "1.2.11",
    clapWrapperVersion = "v0.18.0",
)
```

### Generated C++ Features

- **Real-time safe `process`:** All delay buffers are pre-allocated in `prepare(double sr)`; no memory allocations, locks, logging, or file I/O occur in the audio rendering loop.
- **Parameter smoothing & denormals:** 5ms exponential smoothing per parameter with an automatic `1e-20f` denormal flush.
- **Sample-accurate automation:** `CLAP_EVENT_PARAM_VALUE` events are applied at their exact sample offset (`hdr->time`) within each audio block.
- **CLAP extensions emitted:**
  - `CLAP_EXT_PARAMS` (automatable float parameters)
  - `CLAP_EXT_STATE` (binary save/load of parameter values via CLAP stream)
  - `CLAP_EXT_AUDIO_PORTS` (stereo main bus)
  - `CLAP_EXT_TAIL` (emitted automatically when `Signal.Delay` is present)
  - `CLAP_EXT_GUI` (emitted on Windows when `ui { }` block is present; bridged to VST3 by `clap-wrapper`)
- **Primitive tree-shaking:** DSP classes (`KdspLowpass` and `KdspDelay`) are included in `plugin.cpp` only if the graph uses them.
- **Native Dependency Pinning:** Dependencies (`clap`, `clap-wrapper`, `vst3sdk`) are tracked in `kdsp/versions.properties`.
