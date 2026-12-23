# Gain Plugin Example

A minimal stereo gain plugin with one automatable `gain` parameter (`0.0..2.0`, default `1.0`).

```kotlin
package examples.gain

import kdsp.codegen.CppGenerator
import kdsp.core.plugin
import java.io.File

fun main(args: Array<String>) {
    val graph = plugin(
        id = "com.example.gain",
        name = "Gain",
    ) {
        val gain = param("gain", 0f..2f, default = 1f)
        output(input.gain(gain))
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
.\gradlew.bat :examples:gain:kdspPackage
```
