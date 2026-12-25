# Creating Your First Plugin

## 1. Create a New Project

```powershell
kdsp create my-gain
cd my-gain
```

`kdsp create` generates a standalone Gradle project configured with `dev.kdsp.plugin:0.2.0-SNAPSHOT`:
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

## 4. Package an Installer Wizard

```powershell
kdsp package
```

Outputs a Windows installer wizard in `build/kdsp/installer/my-gain-0.1.0-Setup.exe`.
