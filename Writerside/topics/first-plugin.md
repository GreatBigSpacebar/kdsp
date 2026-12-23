# Creating Your First Plugin

## 1. Create a New Project

```powershell
kdsp create my-gain
cd my-gain
```

`kdsp create` generates a standalone Gradle project with:
- `settings.gradle.kts` & `build.gradle.kts` (configured with `dev.kdsp.plugin`)
- `gradlew` / `gradlew.bat`
- `src/main/kotlin/mygain/Main.kt`
- `.gitignore` and an initial `git init` + `kdspExport`

## 2. Define the Plugin

Open `src/main/kotlin/mygain/Main.kt`:

```kotlin
package mygain

import kdsp.codegen.CppGenerator
import kdsp.core.plugin
import java.io.File

fun main(args: Array<String>) {
    val graph = plugin(
        id = "com.example.mygain",
        name = "my-gain",
    ) {
        val gain = param("gain", 0f..2f, default = 1f)
        output(input.gain(gain))
    }

    val outDir = File(args.firstOrNull() ?: "build/kdsp/src")
    outDir.mkdirs()
    File(outDir, "plugin.cpp").writeText(CppGenerator.generatePluginCpp(graph))
    File(outDir, "CMakeLists.txt").writeText(CppGenerator.generateCMakeLists(graph))
}
```

## 3. Build Binaries

```powershell
kdsp build
```

Built outputs are collected in `build/kdsp/out/`:
- `my-gain.clap`
- `my-gain.vst3`
- `my-gain.exe` (standalone)
