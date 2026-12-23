# kdsp.codegen C++ Generator

`kdsp.codegen` (`commonMain`) translates a validated `PluginGraph` into C++17 source code and a CMake build definition.

## `CppGenerator`

```kotlin
val cpp: String = CppGenerator.generatePluginCpp(graph)
val cmake: String = CppGenerator.generateCMakeLists(
    graph = graph,
    clapVersion = "1.2.11",
    clapWrapperVersion = "v0.18.0",
)
```

### Generated C++ Features

- **Real-time safe `process`:** All delay buffers are allocated in `prepare(double sr)`; no locks, logging, or allocations in `process`.
- **Parameter smoothing & denormals:** 5ms exponential smoothing per parameter with a `1e-20f` denormal flush.
- **Sample-accurate automation:** `CLAP_EVENT_PARAM_VALUE` events are applied at their exact sample offset `hdr->time` within each block.
- **CLAP extensions:**
  - `CLAP_EXT_PARAMS` (automatable float parameters)
  - `CLAP_EXT_STATE` (save/load parameter values)
  - `CLAP_EXT_AUDIO_PORTS` (stereo main bus)
  - `CLAP_EXT_TAIL` (emitted when `Signal.Delay` is used)
  - `CLAP_EXT_GUI` (emitted on Windows when `ui { }` is defined; bridged to VST3 by `clap-wrapper`)
- **Only used primitives emitted:** `KdspLowpass` and `KdspDelay` are included only if the graph uses them.
