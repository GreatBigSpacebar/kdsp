# Filtered Echo Example

A stereo filtered echo with a `tone` lowpass filter, `350.ms` delay with `feedback`, and a custom Win32 knob UI.

```mermaid
flowchart LR
    In["Stereo Input"] --> LP["One-Pole Lowpass (cutoff = tone)"]
    LP --> DL["Stereo Delay (350ms, feedback)"]
    DL --> Out["Stereo Output"]
```

```kotlin
package examples.echo

import kdsp.codegen.CppGenerator
import kdsp.core.ms
import kdsp.core.plugin
import java.io.File

fun main(args: Array<String>) {
    val graph = plugin(
        id = "com.example.echo",
        name = "Echo",
    ) {
        val tone = param("tone", 200f..12_000f, default = 4_000f)
        val feedback = param("feedback", 0f..0.9f, default = 0.35f)
        output(
            input.lowpass(cutoff = tone)
                .delay(time = 350.ms, feedback = feedback)
        )
        ui(width = 320, height = 190) {
            knob(tone, "Tone")
            knob(feedback, "Feedback")
        }
    }

    val outDir = File(args.firstOrNull() ?: "build/kdsp/src")
    outDir.mkdirs()
    File(outDir, "plugin.cpp").writeText(CppGenerator.generatePluginCpp(graph))
    File(outDir, "CMakeLists.txt").writeText(CppGenerator.generateCMakeLists(graph))
    println("Exported ${graph.name} (${graph.id}) to ${outDir.absolutePath}")
}
```

Build and package from the repository root:

```powershell
.\gradlew.bat :examples:echo:kdspPackage
```

Outputs:
- `examples/echo/build/kdsp/out/Echo.clap`
- `examples/echo/build/kdsp/out/Echo.vst3`
- `examples/echo/build/kdsp/out/Echo.exe`
- `examples/echo/build/kdsp/installer/Echo-0.1.0-Setup.exe`
